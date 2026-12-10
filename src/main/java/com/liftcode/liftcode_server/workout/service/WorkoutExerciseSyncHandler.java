package com.liftcode.liftcode_server.workout.service;

import com.liftcode.liftcode_server.common.util.FractionalIndex;
import com.liftcode.liftcode_server.exception.InvalidRequestException;
import com.liftcode.liftcode_server.sync.domain.change.SyncChange;
import com.liftcode.liftcode_server.sync.domain.change.SyncResourceType;
import com.liftcode.liftcode_server.sync.dto.pull.PullResource;
import com.liftcode.liftcode_server.sync.dto.push.PushChange;
import com.liftcode.liftcode_server.sync.dto.push.ResourceVersion;
import com.liftcode.liftcode_server.sync.service.ParsedChange;
import com.liftcode.liftcode_server.sync.service.SyncHandler;
import com.liftcode.liftcode_server.sync.service.SyncService;
import com.liftcode.liftcode_server.sync.service.SyncValuesReader;
import com.liftcode.liftcode_server.user.domain.User;
import com.liftcode.liftcode_server.workout.domain.Workout;
import com.liftcode.liftcode_server.workout.domain.WorkoutExercise;
import com.liftcode.liftcode_server.workout.dto.WorkoutExerciseState;
import com.liftcode.liftcode_server.workout.repository.WorkoutExerciseRepository;
import com.liftcode.liftcode_server.workout.repository.WorkoutRepository;
import com.liftcode.liftcode_server.workout.service.WorkoutExerciseChange.Creation;
import com.liftcode.liftcode_server.workout.service.WorkoutExerciseChange.CreationValues;
import com.liftcode.liftcode_server.workout.service.WorkoutExerciseChange.Deletion;
import com.liftcode.liftcode_server.workout.service.WorkoutExerciseChange.Update;
import com.liftcode.liftcode_server.workout.service.WorkoutExerciseChange.UpdateValues;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.CREATE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.WORKOUT;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.WORKOUT_EXERCISE;

/**
 * Handles {@code WORKOUT_EXERCISE} for sync, as {@code ProgramItemSyncHandler} handles program items.
 * <p>
 * An exercise's workout may be created in the same operation, so the handler checks the workout when it applies
 * the exercise. {@link SyncService} applies workouts before their exercises. The ID is derived from the workout and
 * the exercise key (see {@link WorkoutExercise#idOf}), so two devices that add the same exercise to a workout send
 * the same ID, and the second create is a conflict on that ID.
 * <p>
 * Deleting a workout deletes its exercises in the database without a {@code DELETE} for each exercise, and
 * deleting an exercise deletes its sets. {@link SyncService} calls the handler inside its transaction.
 */
@Component
@RequiredArgsConstructor
class WorkoutExerciseSyncHandler implements SyncHandler {

    private final WorkoutExerciseRepository workoutExerciseRepository;
    private final WorkoutRepository workoutRepository;
    private final SyncValuesReader valuesReader;

    @Override
    public SyncResourceType resourceType() {
        return WORKOUT_EXERCISE;
    }

    @Override
    public WorkoutExerciseChange parse(PushChange pushChange) {
        switch (pushChange.changeKind()) {
            case CREATE -> {
                if (pushChange.baseVersion() != null) {
                    throw new InvalidRequestException(
                            "A create must not have a base version: " + pushChange.resourceType() + " " + pushChange.resourceId());
                }
                CreationValues parsedValues = valuesReader.readAll(pushChange.values(), CreationValues.class);
                requireExerciseKey(parsedValues.exerciseKey());
                requireCanonicalSortKey(parsedValues.sortKey());
                requireDerivedId(pushChange, parsedValues);
                return new Creation(pushChange, parsedValues);
            }
            case UPDATE -> {
                if (pushChange.baseVersion() == null) {
                    throw new InvalidRequestException(
                            "An update must have a base version: " + pushChange.resourceType() + " " + pushChange.resourceId());
                }
                UpdateValues parsedValues = valuesReader.readPartial(pushChange.values(), UpdateValues.class);
                if (parsedValues.sortKey() != null) {
                    requireCanonicalSortKey(parsedValues.sortKey());
                }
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

    private static void requireExerciseKey(String exerciseKey) {
        if (exerciseKey.isBlank()) {
            throw new InvalidRequestException("Field 'exerciseKey' must not be blank");
        }
    }

    private static void requireCanonicalSortKey(String sortKey) {
        if (!FractionalIndex.isCanonical(sortKey)) {
            throw new InvalidRequestException("Field 'sortKey' must be a canonical fractional index");
        }
    }

    /** Rejects an ID that the client did not derive from the workout and the exercise key. */
    private static void requireDerivedId(PushChange pushChange, CreationValues parsedValues) {
        UUID derivedId = WorkoutExercise.idOf(parsedValues.workoutId(), parsedValues.exerciseKey());
        if (!derivedId.equals(pushChange.resourceId())) {
            throw new InvalidRequestException(
                    "Resource ID must be derived from workoutId and exerciseKey: " + pushChange.resourceType()
                            + " " + pushChange.resourceId() + ", expected " + derivedId);
        }
    }

    /**
     * Returns a conflict for each created exercise ID that the user already has, which includes the same exercise
     * added to the same workout on another device, and for each updated or deleted exercise whose base version is
     * not its current version.
     */
    @Override
    public List<ResourceVersion> findConflicts(User user, List<ParsedChange> changes) {
        List<UUID> exerciseIds = changes.stream()
                .map(change -> change.pushChange().resourceId())
                .toList();
        Map<UUID, WorkoutExercise> existingExercises = workoutExerciseRepository.findAllById(exerciseIds).stream()
                .collect(Collectors.toMap(WorkoutExercise::getId, Function.identity()));

        List<ResourceVersion> conflicts = new ArrayList<>();
        for (ParsedChange change : changes) {
            PushChange pushChange = change.pushChange();
            WorkoutExercise existing = existingExercises.get(pushChange.resourceId());

            if (pushChange.changeKind() == CREATE) {
                if (existing != null) {
                    requireOwnedBy(existing, user);
                    conflicts.add(new ResourceVersion(WORKOUT_EXERCISE, existing.getId(), existing.getVersion()));
                }
                continue;
            }

            if (existing == null) {
                throw new InvalidRequestException("Workout exercise not found: " + pushChange.resourceId());
            }
            requireOwnedBy(existing, user);
            if (!existing.getVersion().equals(pushChange.baseVersion())) {
                conflicts.add(new ResourceVersion(WORKOUT_EXERCISE, existing.getId(), existing.getVersion()));
            }
        }
        return conflicts;
    }

    @Override
    public SyncChange apply(User user, ParsedChange change) {
        switch (change) {
            case Creation creation -> {
                PushChange pushChange = creation.pushChange();
                CreationValues parsedValues = creation.parsedValues();

                Workout workout = findOwnedWorkout(user, parsedValues.workoutId());
                requireUnusedSortKey(workout, parsedValues.sortKey());

                WorkoutExercise exercise = workoutExerciseRepository.save(new WorkoutExercise(
                        workout, parsedValues.exerciseKey(), parsedValues.sortKey(), parsedValues.supersetWithNext()));

                return new SyncChange(
                        pushChange.resourceType(),
                        pushChange.resourceId(),
                        pushChange.changeKind(),
                        exercise.getVersion(),
                        valuesReader.toValues(parsedValues));
            }
            case Update update -> {
                PushChange pushChange = update.pushChange();
                UpdateValues parsedValues = update.parsedValues();

                WorkoutExercise exercise = workoutExerciseRepository.findById(pushChange.resourceId())
                        .orElseThrow(() -> new InvalidRequestException(
                                "Workout exercise not found: " + pushChange.resourceId()));

                // The exercise's own key must not count as used, so an unchanged key skips the check.
                if (parsedValues.sortKey() != null && !parsedValues.sortKey().equals(exercise.getSortKey())) {
                    requireUnusedSortKey(exercise.getWorkout(), parsedValues.sortKey());
                    exercise.changeSortKey(parsedValues.sortKey());
                }
                if (parsedValues.supersetWithNext() != null) {
                    exercise.changeSupersetWithNext(parsedValues.supersetWithNext());
                }
                // The version is incremented at flush, and unchanged values leave it as it was.
                workoutExerciseRepository.flush();

                return new SyncChange(
                        pushChange.resourceType(),
                        pushChange.resourceId(),
                        pushChange.changeKind(),
                        exercise.getVersion(),
                        valuesReader.toValues(parsedValues));
            }
            case Deletion deletion -> {
                PushChange pushChange = deletion.pushChange();
                workoutExerciseRepository.deleteById(pushChange.resourceId());

                return new SyncChange(
                        pushChange.resourceType(),
                        pushChange.resourceId(),
                        pushChange.changeKind(),
                        pushChange.baseVersion() + 1,
                        null);
            }
            default -> throw new IllegalArgumentException(
                    "Not a workout exercise change: " + change.pushChange().resourceType());
        }
    }

    /** Returns the user's workout, including one created earlier in the same operation. */
    private Workout findOwnedWorkout(User user, UUID workoutId) {
        Workout workout = workoutRepository.findById(workoutId)
                .orElseThrow(() -> new InvalidRequestException("Workout not found: " + workoutId));
        if (!workout.getUser().getId().equals(user.getId())) {
            throw new InvalidRequestException("Resource belongs to another user: " + WORKOUT + " " + workoutId);
        }
        return workout;
    }

    /** The query flushes exercises saved or moved earlier in the push first, so they count as used. */
    private void requireUnusedSortKey(Workout workout, String sortKey) {
        if (workoutExerciseRepository.existsByWorkoutAndSortKey(workout, sortKey)) {
            throw new InvalidRequestException(
                    "Sort key already used in workout " + workout.getId() + ": " + sortKey);
        }
    }

    @Override
    public List<PullResource> readStates(User user, List<UUID> resourceIds) {
        // The IDs come from this user's change log, but another user may have created a deleted ID again.
        return workoutExerciseRepository.findAllById(resourceIds).stream()
                .filter(exercise -> isOwnedBy(exercise, user))
                .map(exercise -> PullResource.existing(
                        WORKOUT_EXERCISE,
                        exercise.getId(),
                        exercise.getVersion(),
                        new WorkoutExerciseState(
                                exercise.getWorkout().getId(),
                                exercise.getExerciseKey(),
                                exercise.getSortKey(),
                                exercise.isSupersetWithNext())))
                .toList();
    }

    private static void requireOwnedBy(WorkoutExercise exercise, User user) {
        if (!isOwnedBy(exercise, user)) {
            throw new InvalidRequestException(
                    "Resource belongs to another user: " + WORKOUT_EXERCISE + " " + exercise.getId());
        }
    }

    private static boolean isOwnedBy(WorkoutExercise exercise, User user) {
        return exercise.getWorkout().getUser().getId().equals(user.getId());
    }
}
