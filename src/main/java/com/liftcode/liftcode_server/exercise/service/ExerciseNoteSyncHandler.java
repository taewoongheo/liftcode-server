package com.liftcode.liftcode_server.exercise.service;

import com.liftcode.liftcode_server.exception.InvalidRequestException;
import com.liftcode.liftcode_server.exercise.domain.ExerciseNote;
import com.liftcode.liftcode_server.exercise.dto.ExerciseNoteState;
import com.liftcode.liftcode_server.exercise.repository.ExerciseNoteRepository;
import com.liftcode.liftcode_server.exercise.service.ExerciseNoteChange.Creation;
import com.liftcode.liftcode_server.exercise.service.ExerciseNoteChange.CreationValues;
import com.liftcode.liftcode_server.exercise.service.ExerciseNoteChange.Update;
import com.liftcode.liftcode_server.exercise.service.ExerciseNoteChange.UpdateValues;
import com.liftcode.liftcode_server.sync.domain.change.SyncChange;
import com.liftcode.liftcode_server.sync.domain.change.SyncResourceType;
import com.liftcode.liftcode_server.sync.dto.pull.PullResource;
import com.liftcode.liftcode_server.sync.dto.push.PushChange;
import com.liftcode.liftcode_server.sync.dto.push.ResourceVersion;
import com.liftcode.liftcode_server.sync.service.ParsedChange;
import com.liftcode.liftcode_server.sync.service.StoredParents;
import com.liftcode.liftcode_server.sync.service.SyncHandler;
import com.liftcode.liftcode_server.sync.service.SyncValuesReader;
import com.liftcode.liftcode_server.user.domain.User;
import jakarta.annotation.Nullable;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.EXERCISE_NOTE;

/**
 * Handles {@code EXERCISE_NOTE} for sync. A note has a create and an update but no delete: the client has no way
 * to delete a note, and clearing one sends null. A note is deleted only with its user.
 * <p>
 * A note has a random ID, as other resources do. A user has at most one note on each exercise, so two devices that
 * each create a note for one exercise offline push two IDs, and {@link ExerciseNoteSyncRules} gives the later create
 * {@code CONFLICT}.
 */
@Component
@RequiredArgsConstructor
class ExerciseNoteSyncHandler implements SyncHandler {

    private final ExerciseNoteRepository exerciseNoteRepository;
    private final ExerciseCatalog exerciseCatalog;
    private final SyncValuesReader valuesReader;

    @Override
    public SyncResourceType resourceType() {
        return EXERCISE_NOTE;
    }

    @Override
    public ExerciseNoteChange parse(PushChange pushChange) {
        switch (pushChange.changeKind()) {
            case CREATE -> {
                if (pushChange.baseVersion() != null) {
                    throw new InvalidRequestException(
                            "A create must not have a base version: " + pushChange.resourceType() + " " + pushChange.resourceId());
                }
                CreationValues parsedValues = valuesReader.readAll(pushChange.values(), CreationValues.class);
                if (exerciseCatalog.findTrackingType(parsedValues.exerciseKey()).isEmpty()) {
                    throw new InvalidRequestException("Exercise not in the catalog: " + parsedValues.exerciseKey());
                }
                requireValidNote(parsedValues.note());
                return new Creation(pushChange, parsedValues);
            }
            case UPDATE -> {
                if (pushChange.baseVersion() == null) {
                    throw new InvalidRequestException(
                            "An update must have a base version: " + pushChange.resourceType() + " " + pushChange.resourceId());
                }
                UpdateValues parsedValues = valuesReader.readAll(pushChange.values(), UpdateValues.class);
                requireValidNote(parsedValues.note());
                return new Update(pushChange, parsedValues);
            }
            case null, default -> throw new InvalidRequestException(
                    "Unsupported change: " + pushChange.resourceType() + " " + pushChange.changeKind());
        }
    }

    /**
     * Applies the database check on notes before any write, so an invalid note returns 400 instead of failing on
     * the constraint. A cleared note is null, not an empty string. PostgreSQL's {@code trim} removes only spaces,
     * and its {@code length} counts characters rather than UTF-16 code units.
     */
    private static void requireValidNote(@Nullable String note) {
        if (note == null) {
            return;
        }
        String trimmed = StringUtils.trimTrailingCharacter(StringUtils.trimLeadingCharacter(note, ' '), ' ');
        int length = trimmed.codePointCount(0, trimmed.length());
        if (length < 1 || length > ExerciseNote.MAX_NOTE_LENGTH) {
            throw new InvalidRequestException(
                    "Field 'note' must be null or 1 to %d characters long without surrounding spaces"
                            .formatted(ExerciseNote.MAX_NOTE_LENGTH));
        }
    }

    @Override
    public List<ResourceVersion> findConflicts(User user, List<ParsedChange> changes) {
        List<UUID> noteIds = changes.stream()
                .map(change -> change.pushChange().resourceId())
                .toList();
        Map<UUID, ExerciseNote> existingNotes = exerciseNoteRepository.findAllById(noteIds).stream()
                .collect(Collectors.toMap(ExerciseNote::getId, Function.identity()));

        List<ResourceVersion> conflicts = new ArrayList<>();
        for (ParsedChange change : changes) {
            PushChange pushChange = change.pushChange();
            UUID noteId = pushChange.resourceId();
            ExerciseNote existing = existingNotes.get(noteId);

            if (change instanceof Creation) {
                if (existing != null) {
                    requireOwnedBy(existing, user);
                    conflicts.add(new ResourceVersion(EXERCISE_NOTE, noteId, existing.getVersion()));
                }
            } else {
                if (existing == null) {
                    throw new InvalidRequestException("Exercise note not found: " + noteId);
                }
                requireOwnedBy(existing, user);
                if (!existing.getVersion().equals(pushChange.baseVersion())) {
                    conflicts.add(new ResourceVersion(EXERCISE_NOTE, noteId, existing.getVersion()));
                }
            }
        }
        return conflicts;
    }

    @Override
    public Optional<SyncChange> apply(User user, ParsedChange change, StoredParents storedParents) {
        switch (change) {
            case Creation creation -> {
                PushChange pushChange = creation.pushChange();
                CreationValues parsedValues = creation.parsedValues();

                ExerciseNote note = exerciseNoteRepository.save(new ExerciseNote(
                        pushChange.resourceId(), user, parsedValues.exerciseKey(), parsedValues.note()));

                return Optional.of(new SyncChange(
                        pushChange.resourceType(),
                        pushChange.resourceId(),
                        pushChange.changeKind(),
                        note.getVersion(),
                        valuesReader.toValues(parsedValues)));
            }
            case Update update -> {
                PushChange pushChange = update.pushChange();
                UpdateValues parsedValues = update.parsedValues();

                ExerciseNote note = exerciseNoteRepository.findById(pushChange.resourceId())
                        .orElseThrow(() -> new InvalidRequestException(
                                "Exercise note not found: " + pushChange.resourceId()));

                UpdateValues storedValues = UpdateValues.of(note);
                note.changeNote(parsedValues.note());
                // The version is incremented at flush, and an unchanged note leaves it as it was.
                exerciseNoteRepository.flush();

                return Optional.of(new SyncChange(
                        pushChange.resourceType(),
                        pushChange.resourceId(),
                        pushChange.changeKind(),
                        note.getVersion(),
                        valuesReader.toChangedValues(storedValues, parsedValues)));
            }
            default -> throw new IllegalArgumentException(
                    "Not an exercise note change: " + change.pushChange().resourceType());
        }
    }

    private static void requireOwnedBy(ExerciseNote note, User user) {
        if (!isOwnedBy(note, user)) {
            throw new InvalidRequestException("Resource belongs to another user: " + EXERCISE_NOTE + " " + note.getId());
        }
    }

    private static boolean isOwnedBy(ExerciseNote note, User user) {
        return note.getUser().getId().equals(user.getId());
    }

    @Override
    public List<UUID> findIds(User user) {
        return exerciseNoteRepository.findIds(user);
    }

    @Override
    public List<PullResource> readStates(User user, List<UUID> resourceIds) {
        // The IDs come from this user's change log, but another user may have created the same random ID.
        return exerciseNoteRepository.findAllById(resourceIds).stream()
                .filter(note -> isOwnedBy(note, user))
                .map(note -> PullResource.existing(
                        EXERCISE_NOTE,
                        note.getId(),
                        note.getVersion(),
                        new ExerciseNoteState(note.getExerciseKey(), note.getNote())))
                .toList();
    }
}
