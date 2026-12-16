package com.liftcode.liftcode_server.setting.service;

import com.liftcode.liftcode_server.exception.InvalidRequestException;
import com.liftcode.liftcode_server.exercise.service.ExerciseCatalog;
import com.liftcode.liftcode_server.setting.domain.RestTimerExerciseOverride;
import com.liftcode.liftcode_server.setting.dto.RestTimerExerciseOverrideState;
import com.liftcode.liftcode_server.setting.repository.RestTimerExerciseOverrideRepository;
import com.liftcode.liftcode_server.setting.service.RestTimerExerciseOverrideChange.Creation;
import com.liftcode.liftcode_server.setting.service.RestTimerExerciseOverrideChange.CreationValues;
import com.liftcode.liftcode_server.setting.service.RestTimerExerciseOverrideChange.Deletion;
import com.liftcode.liftcode_server.setting.service.RestTimerExerciseOverrideChange.Update;
import com.liftcode.liftcode_server.setting.service.RestTimerExerciseOverrideChange.UpdateValues;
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

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.CREATE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.REST_TIMER_EXERCISE_OVERRIDE;

/**
 * Handles {@code REST_TIMER_EXERCISE_OVERRIDE} for sync. A user has at most one override for each catalog exercise,
 * which {@link SettingSyncRules} checks when one is created. The exercise never changes, so an update sends only the
 * duration. A null duration clears the override and keeps the row; a delete removes it.
 */
@Component
@RequiredArgsConstructor
class RestTimerExerciseOverrideSyncHandler implements SyncHandler {

    private final RestTimerExerciseOverrideRepository overrideRepository;
    private final ExerciseCatalog exerciseCatalog;
    private final SyncValuesReader valuesReader;

    @Override
    public SyncResourceType resourceType() {
        return REST_TIMER_EXERCISE_OVERRIDE;
    }

    @Override
    public RestTimerExerciseOverrideChange parse(PushChange pushChange) {
        switch (pushChange.changeKind()) {
            case CREATE -> {
                if (pushChange.baseVersion() != null) {
                    throw new InvalidRequestException(
                            "A create must not have a base version: " + pushChange.resourceType() + " " + pushChange.resourceId());
                }
                CreationValues parsedValues = valuesReader.readAll(pushChange.values(), CreationValues.class);
                if (exerciseCatalog.findTrackingType(parsedValues.exerciseId()).isEmpty()) {
                    throw new InvalidRequestException("Exercise not in the catalog: " + parsedValues.exerciseId());
                }
                requireValidDuration(parsedValues.duration());
                return new Creation(pushChange, parsedValues);
            }
            case UPDATE -> {
                if (pushChange.baseVersion() == null) {
                    throw new InvalidRequestException(
                            "An update must have a base version: " + pushChange.resourceType() + " " + pushChange.resourceId());
                }
                UpdateValues parsedValues = valuesReader.readAll(pushChange.values(), UpdateValues.class);
                requireValidDuration(parsedValues.duration());
                return new Update(pushChange, parsedValues);
            }
            case DELETE -> {
                if (pushChange.baseVersion() == null) {
                    throw new InvalidRequestException(
                            "A delete must have a base version: " + pushChange.resourceType() + " " + pushChange.resourceId());
                }
                if (pushChange.values() != null) {
                    throw new InvalidRequestException(
                            "A delete must not have values: " + pushChange.resourceType() + " " + pushChange.resourceId());
                }
                return new Deletion(pushChange);
            }
            case null, default -> throw new InvalidRequestException(
                    "Unsupported change: " + pushChange.resourceType() + " " + pushChange.changeKind());
        }
    }

    /** A duration is whole seconds, and zero turns the wait off. Null clears the override. */
    private static void requireValidDuration(@Nullable Integer duration) {
        if (duration != null && duration < 0) {
            throw new InvalidRequestException("Field 'duration' must be null or 0 or greater");
        }
    }

    /**
     * Returns a conflict for each created override ID that the user already has, and for each updated or deleted
     * override whose base version is not its current version.
     */
    @Override
    public List<ResourceVersion> findConflicts(User user, List<ParsedChange> changes) {
        List<UUID> overrideIds = changes.stream()
                .map(change -> change.pushChange().resourceId())
                .toList();
        Map<UUID, RestTimerExerciseOverride> existingOverrides = overrideRepository.findAllById(overrideIds).stream()
                .collect(Collectors.toMap(RestTimerExerciseOverride::getId, Function.identity()));

        List<ResourceVersion> conflicts = new ArrayList<>();
        for (ParsedChange change : changes) {
            PushChange pushChange = change.pushChange();
            RestTimerExerciseOverride existing = existingOverrides.get(pushChange.resourceId());

            if (pushChange.changeKind() == CREATE) {
                if (existing != null) {
                    requireOwnedBy(existing, user);
                    conflicts.add(new ResourceVersion(REST_TIMER_EXERCISE_OVERRIDE, existing.getId(), existing.getVersion()));
                }
                continue;
            }

            if (existing == null) {
                throw new InvalidRequestException("Rest timer exercise override not found: " + pushChange.resourceId());
            }
            requireOwnedBy(existing, user);
            if (!existing.getVersion().equals(pushChange.baseVersion())) {
                conflicts.add(new ResourceVersion(REST_TIMER_EXERCISE_OVERRIDE, existing.getId(), existing.getVersion()));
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

                RestTimerExerciseOverride override = overrideRepository.save(new RestTimerExerciseOverride(
                        pushChange.resourceId(), user, parsedValues.exerciseId(), parsedValues.duration()));

                return Optional.of(new SyncChange(
                        pushChange.resourceType(),
                        pushChange.resourceId(),
                        pushChange.changeKind(),
                        override.getVersion(),
                        valuesReader.toValues(parsedValues)));
            }
            case Update update -> {
                PushChange pushChange = update.pushChange();
                UpdateValues parsedValues = update.parsedValues();

                RestTimerExerciseOverride override = overrideRepository.findById(pushChange.resourceId())
                        .orElseThrow(() -> new InvalidRequestException(
                                "Rest timer exercise override not found: " + pushChange.resourceId()));
                UpdateValues storedValues = UpdateValues.of(override);
                override.changeDuration(parsedValues.duration());
                // The version is incremented at flush, and an unchanged override leaves it as it was.
                overrideRepository.flush();

                return Optional.of(new SyncChange(
                        pushChange.resourceType(),
                        pushChange.resourceId(),
                        pushChange.changeKind(),
                        override.getVersion(),
                        valuesReader.toChangedValues(storedValues, parsedValues)));
            }
            case Deletion deletion -> {
                PushChange pushChange = deletion.pushChange();
                overrideRepository.deleteById(pushChange.resourceId());

                return Optional.of(new SyncChange(
                        pushChange.resourceType(),
                        pushChange.resourceId(),
                        pushChange.changeKind(),
                        pushChange.baseVersion() + 1,
                        null));
            }
            default -> throw new IllegalArgumentException(
                    "Not a rest timer exercise override change: " + change.pushChange().resourceType());
        }
    }

    @Override
    public List<UUID> findIds(User user) {
        return overrideRepository.findIds(user);
    }

    @Override
    public List<PullResource> readStates(User user, List<UUID> resourceIds) {
        // The IDs come from this user's change log, but another user may have created a deleted ID again.
        return overrideRepository.findAllById(resourceIds).stream()
                .filter(override -> isOwnedBy(override, user))
                .map(override -> PullResource.existing(REST_TIMER_EXERCISE_OVERRIDE, override.getId(),
                        override.getVersion(),
                        new RestTimerExerciseOverrideState(override.getExerciseId(), override.getDuration())))
                .toList();
    }

    private static void requireOwnedBy(RestTimerExerciseOverride override, User user) {
        if (!isOwnedBy(override, user)) {
            throw new InvalidRequestException(
                    "Resource belongs to another user: " + REST_TIMER_EXERCISE_OVERRIDE + " " + override.getId());
        }
    }

    private static boolean isOwnedBy(RestTimerExerciseOverride override, User user) {
        return override.getUser().getId().equals(user.getId());
    }
}
