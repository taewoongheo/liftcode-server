package com.liftcode.liftcode_server.workout.service;

import com.liftcode.liftcode_server.common.util.FractionalIndex;
import com.liftcode.liftcode_server.exercise.service.ExerciseCatalog;
import com.liftcode.liftcode_server.exception.InvalidRequestException;
import com.liftcode.liftcode_server.sync.domain.change.SyncChange;
import com.liftcode.liftcode_server.sync.domain.change.SyncResourceType;
import com.liftcode.liftcode_server.sync.dto.pull.PullResource;
import com.liftcode.liftcode_server.sync.dto.push.PushChange;
import com.liftcode.liftcode_server.sync.dto.push.ResourceVersion;
import com.liftcode.liftcode_server.sync.service.ParsedChange;
import com.liftcode.liftcode_server.sync.service.RuleConflicts;
import com.liftcode.liftcode_server.sync.service.SyncHandler;
import com.liftcode.liftcode_server.sync.service.SyncService;
import com.liftcode.liftcode_server.sync.service.SyncValuesReader;
import com.liftcode.liftcode_server.user.domain.User;
import com.liftcode.liftcode_server.workout.domain.ExerciseLineup;
import com.liftcode.liftcode_server.workout.domain.ExerciseLineup.Slot;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
 * the exercise. {@link SyncService} applies workouts before their exercises.
 * <p>
 * An exercise must be in the {@link ExerciseCatalog}, and its exercise key never changes.
 * <p>
 * Each workout must keep the rules of {@link ExerciseLineup}, distinct sort keys, and at most
 * {@link Workout#MAX_EXERCISES} exercises. Two devices can each follow these rules and break them together, by
 * changing different exercises, so {@link #findConflicts} checks the state that the operation would leave, before
 * anything is applied, and a broken rule is a conflict on the other device's exercises.
 * <p>
 * Deleting a workout deletes its exercises in the database without a {@code DELETE} for each exercise, and
 * deleting an exercise deletes its sets. {@link SyncService} calls the handler inside its transaction.
 */
@Component
@RequiredArgsConstructor
class WorkoutExerciseSyncHandler implements SyncHandler {

    private final WorkoutExerciseRepository workoutExerciseRepository;
    private final WorkoutRepository workoutRepository;
    private final ExerciseCatalog exerciseCatalog;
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
                return new Creation(pushChange, parsedValues);
            }
            case UPDATE -> {
                if (pushChange.baseVersion() == null) {
                    throw new InvalidRequestException(
                            "An update must have a base version: " + pushChange.resourceType() + " " + pushChange.resourceId());
                }
                UpdateValues parsedValues = valuesReader.readAll(pushChange.values(), UpdateValues.class);
                requireCanonicalSortKey(parsedValues.sortKey());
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

    private void requireExerciseKey(String exerciseKey) {
        if (exerciseKey.isBlank()) {
            throw new InvalidRequestException("Field 'exerciseKey' must not be blank");
        }
        if (exerciseCatalog.findTrackingType(exerciseKey).isEmpty()) {
            throw new InvalidRequestException("Exercise not in the catalog: " + exerciseKey);
        }
    }

    private static void requireCanonicalSortKey(String sortKey) {
        if (!FractionalIndex.isCanonical(sortKey)) {
            throw new InvalidRequestException("Field 'sortKey' must be a canonical fractional index");
        }
    }

    /**
     * Returns a conflict for each created exercise ID that the user already has, as program item creates do,
     * and for each updated or deleted exercise whose base version is not its current version.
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
        if (!conflicts.isEmpty()) {
            return conflicts;
        }
        return findBrokenRules(user, changes, existingExercises);
    }

    /**
     * Checks the rules each workout keeps, over the stored exercises of the workouts the changes touch. Two devices
     * can break a rule together by changing different exercises, so a broken rule is a conflict on the other
     * device's exercises. A workout created in the same operation has no stored exercises.
     */
    private List<ResourceVersion> findBrokenRules(User user, List<ParsedChange> changes,
                                                  Map<UUID, WorkoutExercise> existingExercises) {
        Set<UUID> workoutIds = changes.stream()
                .map(change -> workoutIdOf(change, existingExercises))
                .collect(Collectors.toSet());
        List<WorkoutExercise> storedExercises = workoutExerciseRepository.findAllInWorkouts(user, workoutIds);

        List<ResourceVersion> takenSortKeys = findTakenSortKeys(changes, storedExercises, existingExercises);
        if (!takenSortKeys.isEmpty()) {
            return takenSortKeys;
        }

        RuleConflicts conflicts = new RuleConflicts(WORKOUT_EXERCISE, changes,
                storedExercises.stream().collect(Collectors.toMap(WorkoutExercise::getId, WorkoutExercise::getVersion)));
        lineupsAfter(changes, storedExercises, existingExercises).forEach((workoutId, lineup) -> {
            checkExerciseLimit(conflicts, workoutId, lineup);
            checkEachExerciseOnce(conflicts, workoutId, lineup);
            checkSupersetsLinked(conflicts, workoutId, lineup);
        });
        return conflicts.toList();
    }

    /**
     * Returns the stored exercises in the same workout whose {@code sortKey} a change in the operation also uses.
     * <p>
     * Two devices that add an exercise at the same position while offline can pick the same {@code sortKey}. The
     * exercise that reached the server first keeps it, and the later change is a conflict on that exercise.
     * <p>
     * Exercises that the operation itself changes are not compared. A client picks a new {@code sortKey} between
     * the keys it already knows, so it never picks the key of an exercise it changes.
     */
    private static List<ResourceVersion> findTakenSortKeys(List<ParsedChange> changes,
                                                           List<WorkoutExercise> storedExercises,
                                                           Map<UUID, WorkoutExercise> existingExercises) {
        Set<UUID> changedIds = changes.stream().map(change -> change.pushChange().resourceId()).collect(Collectors.toSet());
        List<WorkoutExercise> otherExercises = storedExercises.stream()
                .filter(exercise -> !changedIds.contains(exercise.getId()))
                .toList();

        List<ResourceVersion> conflicts = new ArrayList<>();
        for (ParsedChange change : changes) {
            String sortKey = switch (change) {
                case Creation creation -> creation.parsedValues().sortKey();
                case Update update -> update.parsedValues().sortKey();
                default -> null;
            };
            if (sortKey == null) {
                continue;
            }
            UUID workoutId = workoutIdOf(change, existingExercises);
            otherExercises.stream()
                    .filter(exercise -> exercise.getWorkout().getId().equals(workoutId)
                            && exercise.getSortKey().equals(sortKey))
                    .forEach(exercise -> conflicts.add(
                            new ResourceVersion(WORKOUT_EXERCISE, exercise.getId(), exercise.getVersion())));
        }
        return conflicts;
    }

    /** Two devices that each add exercises offline can together pass the limit that each of them keeps. */
    private static void checkExerciseLimit(RuleConflicts conflicts, UUID workoutId, ExerciseLineup lineup) {
        List<UUID> exerciseIds = lineup.exerciseIds();
        if (exerciseIds.size() > Workout.MAX_EXERCISES) {
            conflicts.add("Workout " + workoutId + " has more than " + Workout.MAX_EXERCISES + " exercises", exerciseIds);
        }
    }

    /** The client adds an exercise to a workout once, but two devices that add it offline would each add it. */
    private static void checkEachExerciseOnce(RuleConflicts conflicts, UUID workoutId, ExerciseLineup lineup) {
        lineup.repeatedExercises().forEach((exerciseKey, exerciseIds) -> conflicts.add(
                "Exercise added to workout " + workoutId + " more than once: " + exerciseKey, exerciseIds));
    }

    /** Moving an exercise between a pair, or linking an exercise that another device linked, breaks a superset. */
    private static void checkSupersetsLinked(RuleConflicts conflicts, UUID workoutId, ExerciseLineup lineup) {
        List<UUID> broken = lineup.brokenSupersetLinks();
        if (!broken.isEmpty()) {
            conflicts.add("Superset link broken in workout " + workoutId, broken);
        }
    }

    /** Returns each workout the changes touch, with its exercises as the operation would leave them. */
    private static Map<UUID, ExerciseLineup> lineupsAfter(List<ParsedChange> changes,
                                                         List<WorkoutExercise> storedExercises,
                                                         Map<UUID, WorkoutExercise> existingExercises) {
        Map<UUID, Map<UUID, Slot>> slotsByWorkout = new LinkedHashMap<>();
        for (WorkoutExercise exercise : storedExercises) {
            slotsByWorkout.computeIfAbsent(exercise.getWorkout().getId(), id -> new LinkedHashMap<>())
                    .put(exercise.getId(), Slot.of(exercise));
        }

        for (ParsedChange change : changes) {
            UUID exerciseId = change.pushChange().resourceId();
            Map<UUID, Slot> slots = slotsByWorkout.computeIfAbsent(
                    workoutIdOf(change, existingExercises), id -> new LinkedHashMap<>());
            switch (change) {
                case Creation creation -> {
                    CreationValues values = creation.parsedValues();
                    slots.put(exerciseId, new Slot(exerciseId, values.exerciseKey(), values.sortKey(), values.supersetWith()));
                }
                case Update update -> {
                    UpdateValues values = update.parsedValues();
                    slots.put(exerciseId, slots.get(exerciseId).with(values.sortKey(), values.supersetWith()));
                }
                case Deletion deletion -> slots.remove(exerciseId);
                default -> throw new IllegalArgumentException(
                        "Not a workout exercise change: " + change.pushChange().resourceType());
            }
        }

        Map<UUID, ExerciseLineup> lineups = new LinkedHashMap<>();
        slotsByWorkout.forEach((workoutId, slots) -> lineups.put(workoutId, new ExerciseLineup(slots.values())));
        return lineups;
    }

    /** A created exercise names its workout. An updated or deleted one is stored, so its workout is known. */
    private static UUID workoutIdOf(ParsedChange change, Map<UUID, WorkoutExercise> existingExercises) {
        return change instanceof Creation creation
                ? creation.parsedValues().workoutId()
                : existingExercises.get(change.pushChange().resourceId()).getWorkout().getId();
    }

    @Override
    public SyncChange apply(User user, ParsedChange change) {
        switch (change) {
            case Creation creation -> {
                PushChange pushChange = creation.pushChange();
                CreationValues parsedValues = creation.parsedValues();

                Workout workout = findOwnedWorkout(user, parsedValues.workoutId());

                WorkoutExercise exercise = workoutExerciseRepository.save(new WorkoutExercise(
                        pushChange.resourceId(),
                        workout,
                        parsedValues.exerciseKey(),
                        parsedValues.sortKey(),
                        parsedValues.supersetWith()));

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

                UpdateValues storedValues = UpdateValues.of(exercise);
                exercise.changeSortKey(parsedValues.sortKey());
                exercise.changeSupersetWith(parsedValues.supersetWith());
                // The version is incremented at flush, and unchanged values leave it as it was.
                workoutExerciseRepository.flush();

                return new SyncChange(
                        pushChange.resourceType(),
                        pushChange.resourceId(),
                        pushChange.changeKind(),
                        exercise.getVersion(),
                        valuesReader.toChangedValues(storedValues, parsedValues));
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
                                exercise.getSupersetWith())))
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
