package com.liftcode.liftcode_server.workout.service;

import com.liftcode.liftcode_server.common.util.FractionalIndex;
import com.liftcode.liftcode_server.exception.InvalidRequestException;
import com.liftcode.liftcode_server.sync.domain.change.SyncChange;
import com.liftcode.liftcode_server.sync.domain.change.SyncResourceType;
import com.liftcode.liftcode_server.sync.dto.pull.PullResource;
import com.liftcode.liftcode_server.sync.dto.push.PushChange;
import com.liftcode.liftcode_server.sync.dto.push.ResourceVersion;
import com.liftcode.liftcode_server.sync.service.ParsedChange;
import com.liftcode.liftcode_server.sync.service.ResourceKey;
import com.liftcode.liftcode_server.sync.service.StoredParents;
import com.liftcode.liftcode_server.sync.service.SyncHandler;
import com.liftcode.liftcode_server.sync.service.SyncService;
import com.liftcode.liftcode_server.sync.service.SyncValuesReader;
import com.liftcode.liftcode_server.user.domain.User;
import com.liftcode.liftcode_server.workout.domain.WorkoutExercise;
import com.liftcode.liftcode_server.workout.domain.WorkoutSet;
import com.liftcode.liftcode_server.workout.domain.WorkoutSet.Targets;
import com.liftcode.liftcode_server.workout.dto.WorkoutSetState;
import com.liftcode.liftcode_server.workout.repository.WorkoutExerciseRepository;
import com.liftcode.liftcode_server.workout.repository.WorkoutSetRepository;
import com.liftcode.liftcode_server.workout.service.WorkoutSetChange.Creation;
import com.liftcode.liftcode_server.workout.service.WorkoutSetChange.CreationValues;
import com.liftcode.liftcode_server.workout.service.WorkoutSetChange.Deletion;
import com.liftcode.liftcode_server.workout.service.WorkoutSetChange.Update;
import com.liftcode.liftcode_server.workout.service.WorkoutSetChange.UpdateValues;
import jakarta.annotation.Nullable;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.CREATE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.WORKOUT_EXERCISE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.WORKOUT_SET;

/**
 * Handles {@code WORKOUT_SET} for sync, as {@link WorkoutExerciseSyncHandler} handles exercises.
 * <p>
 * A set's exercise may be created in the same operation, so the handler checks the exercise when it applies the
 * set. {@link SyncService} applies exercises before their sets, and the sets of an operation in the order the client
 * sent them, so a client sends the first set of a group before the sets that point to it.
 * <p>
 * The rules each exercise keeps with its sets, including what a set may hold for what its exercise measures, are
 * checked by {@link WorkoutSyncRules}, which sees an exercise swap and the changes to its sets together.
 * <p>
 * Deleting an exercise deletes its sets, and deleting the first set of a group deletes the group, in the database
 * without a {@code DELETE} for each set. {@link SyncService} calls the handler inside its transaction.
 */
@Component
@RequiredArgsConstructor
class WorkoutSetSyncHandler implements SyncHandler {

    private final WorkoutSetRepository workoutSetRepository;
    private final WorkoutExerciseRepository workoutExerciseRepository;
    private final SyncValuesReader valuesReader;

    @Override
    public SyncResourceType resourceType() {
        return WORKOUT_SET;
    }

    @Override
    public WorkoutSetChange parse(PushChange pushChange) {
        switch (pushChange.changeKind()) {
            case CREATE -> {
                if (pushChange.baseVersion() != null) {
                    throw new InvalidRequestException(
                            "A create must not have a base version: " + pushChange.resourceType() + " " + pushChange.resourceId());
                }
                CreationValues parsedValues = valuesReader.readAll(pushChange.values(), CreationValues.class);
                requireCanonicalSortKey(parsedValues.sortKey());
                requireNotOwnParent(pushChange.resourceId(), parsedValues.parentWorkoutSetId());
                requireTargetsInRange(parsedValues.targets());
                return new Creation(pushChange, parsedValues);
            }
            case UPDATE -> {
                if (pushChange.baseVersion() == null) {
                    throw new InvalidRequestException(
                            "An update must have a base version: " + pushChange.resourceType() + " " + pushChange.resourceId());
                }
                UpdateValues parsedValues = valuesReader.readAll(pushChange.values(), UpdateValues.class);
                requireCanonicalSortKey(parsedValues.sortKey());
                requireNotOwnParent(pushChange.resourceId(), parsedValues.parentWorkoutSetId());
                requireTargetsInRange(parsedValues.targets());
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

    private static void requireCanonicalSortKey(String sortKey) {
        if (!FractionalIndex.isCanonical(sortKey)) {
            throw new InvalidRequestException("Field 'sortKey' must be a canonical fractional index");
        }
    }

    private static void requireNotOwnParent(UUID setId, @Nullable UUID parentSetId) {
        if (setId.equals(parentSetId)) {
            throw new InvalidRequestException("A set cannot be its own parent: " + setId);
        }
    }

    /** Checks each target on its own. Which targets a set needs depends on its exercise ({@link WorkoutSyncRules}). */
    private static void requireTargetsInRange(Targets targets) {
        requireInRange("targetRepsMin", targets.repsMin(), WorkoutSet.MAX_REPS);
        requireInRange("targetRepsMax", targets.repsMax(), WorkoutSet.MAX_REPS);
        if (targets.repsMin() != null && targets.repsMax() != null && targets.repsMin() > targets.repsMax()) {
            throw new InvalidRequestException("Field 'targetRepsMin' must not be greater than 'targetRepsMax'");
        }
        requireInRange("targetDurationSeconds", targets.durationSeconds(), WorkoutSet.MAX_DURATION_SECONDS);
        Double distance = targets.distance();
        if (distance != null && !(distance >= 0 && distance <= WorkoutSet.MAX_DISTANCE)) {
            throw new InvalidRequestException(
                    "Field 'targetDistance' must be from 0 to %s".formatted(WorkoutSet.MAX_DISTANCE));
        }
    }

    private static void requireInRange(String field, @Nullable Integer value, int max) {
        if (value != null && (value < 0 || value > max)) {
            throw new InvalidRequestException("Field '%s' must be from 0 to %d".formatted(field, max));
        }
    }

    /**
     * Returns a conflict for each created set ID that the user already has, as exercise creates do, and for each
     * updated or deleted set whose base version is not its current version.
     */
    @Override
    public List<ResourceVersion> findConflicts(User user, List<ParsedChange> changes) {
        List<UUID> setIds = changes.stream()
                .map(change -> change.pushChange().resourceId())
                .toList();
        Map<UUID, WorkoutSet> existingSets = workoutSetRepository.findAllById(setIds).stream()
                .collect(Collectors.toMap(WorkoutSet::getId, Function.identity()));

        List<ResourceVersion> conflicts = new ArrayList<>();
        for (ParsedChange change : changes) {
            PushChange pushChange = change.pushChange();
            WorkoutSet existing = existingSets.get(pushChange.resourceId());

            if (pushChange.changeKind() == CREATE) {
                if (existing != null) {
                    requireOwnedBy(existing, user);
                    conflicts.add(new ResourceVersion(WORKOUT_SET, existing.getId(), existing.getVersion()));
                }
                continue;
            }

            if (existing == null) {
                throw new InvalidRequestException("Workout set not found: " + pushChange.resourceId());
            }
            requireOwnedBy(existing, user);
            if (!existing.getVersion().equals(pushChange.baseVersion())) {
                conflicts.add(new ResourceVersion(WORKOUT_SET, existing.getId(), existing.getVersion()));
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
                if (storedParents.isDeleted(WORKOUT_EXERCISE, parsedValues.workoutExerciseId(), workoutExerciseRepository)
                        || storedParents.isDeleted(WORKOUT_SET, parsedValues.parentWorkoutSetId(), workoutSetRepository)) {
                    return Optional.empty();
                }

                WorkoutExercise exercise = findOwnedExercise(user, parsedValues.workoutExerciseId());
                WorkoutSet set = new WorkoutSet(
                        pushChange.resourceId(),
                        exercise,
                        findParent(parsedValues.parentWorkoutSetId()),
                        parsedValues.sortKey(),
                        parsedValues.setType(),
                        parsedValues.targets());
                workoutSetRepository.save(set);

                return Optional.of(new SyncChange(
                        pushChange.resourceType(),
                        pushChange.resourceId(),
                        pushChange.changeKind(),
                        set.getVersion(),
                        valuesReader.toValues(parsedValues)));
            }
            case Update update -> {
                PushChange pushChange = update.pushChange();
                if (!workoutSetRepository.existsById(pushChange.resourceId())) {
                    // findConflicts found it stored, so a parent deleted earlier in this operation took it.
                    return Optional.empty();
                }
                UpdateValues parsedValues = update.parsedValues();

                WorkoutSet set = workoutSetRepository.findById(pushChange.resourceId())
                        .orElseThrow(() -> new InvalidRequestException(
                                "Workout set not found: " + pushChange.resourceId()));

                UpdateValues storedValues = UpdateValues.of(set);
                set.changeParentWorkoutSet(findParent(parsedValues.parentWorkoutSetId()));
                set.changeSortKey(parsedValues.sortKey());
                set.changeSetType(parsedValues.setType());
                set.changeTargets(parsedValues.targets());
                // The version is incremented at flush, and unchanged values leave it as it was.
                workoutSetRepository.flush();

                return Optional.of(new SyncChange(
                        pushChange.resourceType(),
                        pushChange.resourceId(),
                        pushChange.changeKind(),
                        set.getVersion(),
                        valuesReader.toChangedValues(storedValues, parsedValues)));
            }
            case Deletion deletion -> {
                PushChange pushChange = deletion.pushChange();
                if (!workoutSetRepository.existsById(pushChange.resourceId())) {
                    // findConflicts found it stored, so a parent deleted earlier in this operation took it.
                    return Optional.empty();
                }
                workoutSetRepository.deleteById(pushChange.resourceId());

                return Optional.of(new SyncChange(
                        pushChange.resourceType(),
                        pushChange.resourceId(),
                        pushChange.changeKind(),
                        pushChange.baseVersion() + 1,
                        null));
            }
            default -> throw new IllegalArgumentException(
                    "Not a workout set change: " + change.pushChange().resourceType());
        }
    }

    /** Returns the user's exercise, including one created earlier in the same operation. */
    private WorkoutExercise findOwnedExercise(User user, UUID exerciseId) {
        WorkoutExercise exercise = workoutExerciseRepository.findById(exerciseId)
                .orElseThrow(() -> new InvalidRequestException("Workout exercise not found: " + exerciseId));
        if (!exercise.getWorkout().getUser().getId().equals(user.getId())) {
            throw new InvalidRequestException("Resource belongs to another user: " + WORKOUT_EXERCISE + " " + exerciseId);
        }
        return exercise;
    }

    /**
     * Returns the parent set, which {@link WorkoutSyncRules} found in the same exercise. A parent created later in the
     * operation is not saved yet.
     */
    private @Nullable WorkoutSet findParent(@Nullable UUID parentSetId) {
        if (parentSetId == null) {
            return null;
        }
        return workoutSetRepository.findById(parentSetId)
                .orElseThrow(() -> new InvalidRequestException(
                        "Parent set not found, or sent after its child: " + parentSetId));
    }

    @Override
    public List<ResourceKey> parentsOf(ParsedChange change) {
        if (!(change instanceof Creation creation)) {
            return List.of();
        }
        List<ResourceKey> parents = new ArrayList<>();
        if (creation.parsedValues().workoutExerciseId() != null) {
            parents.add(new ResourceKey(WORKOUT_EXERCISE, creation.parsedValues().workoutExerciseId()));
        }
        if (creation.parsedValues().parentWorkoutSetId() != null) {
            parents.add(new ResourceKey(WORKOUT_SET, creation.parsedValues().parentWorkoutSetId()));
        }
        return parents;
    }


    @Override
    public Set<UUID> findStoredIds(Collection<UUID> ids) {
        return workoutSetRepository.findAllById(ids).stream().map(WorkoutSet::getId).collect(Collectors.toSet());
    }

    @Override
    public List<UUID> findIds(User user) {
        return workoutSetRepository.findIds(user);
    }

    @Override
    public List<PullResource> readStates(User user, List<UUID> resourceIds) {
        // The IDs come from this user's change log, but another user may have created a deleted ID again.
        return workoutSetRepository.findAllById(resourceIds).stream()
                .filter(set -> isOwnedBy(set, user))
                .map(set -> PullResource.existing(
                        WORKOUT_SET,
                        set.getId(),
                        set.getVersion(),
                        new WorkoutSetState(
                                set.getWorkoutExercise().getId(),
                                set.getParentWorkoutSet() != null ? set.getParentWorkoutSet().getId() : null,
                                set.getSortKey(),
                                set.getSetType(),
                                set.getTargetRepsMin(),
                                set.getTargetRepsMax(),
                                set.getTargetDurationSeconds(),
                                set.getTargetDistance())))
                .toList();
    }

    private static void requireOwnedBy(WorkoutSet set, User user) {
        if (!isOwnedBy(set, user)) {
            throw new InvalidRequestException("Resource belongs to another user: " + WORKOUT_SET + " " + set.getId());
        }
    }

    private static boolean isOwnedBy(WorkoutSet set, User user) {
        return set.getWorkoutExercise().getWorkout().getUser().getId().equals(user.getId());
    }
}
