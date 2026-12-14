package com.liftcode.liftcode_server.workout.service;

import com.liftcode.liftcode_server.exception.InvalidRequestException;
import com.liftcode.liftcode_server.exercise.domain.TrackingType;
import com.liftcode.liftcode_server.exercise.service.ExerciseCatalog;
import com.liftcode.liftcode_server.sync.dto.push.ResourceVersion;
import com.liftcode.liftcode_server.sync.service.ParsedChange;
import com.liftcode.liftcode_server.sync.service.ResourceKey;
import com.liftcode.liftcode_server.sync.service.RuleConflicts;
import com.liftcode.liftcode_server.sync.service.SyncRules;
import com.liftcode.liftcode_server.sync.service.SyncService;
import com.liftcode.liftcode_server.user.domain.User;
import com.liftcode.liftcode_server.workout.domain.SetType;
import com.liftcode.liftcode_server.workout.domain.Workout;
import com.liftcode.liftcode_server.workout.domain.WorkoutExercise;
import com.liftcode.liftcode_server.workout.domain.WorkoutSet.Targets;
import com.liftcode.liftcode_server.workout.domain.WorkoutSet;
import com.liftcode.liftcode_server.workout.repository.WorkoutExerciseRepository;
import com.liftcode.liftcode_server.workout.repository.WorkoutRepository;
import com.liftcode.liftcode_server.workout.repository.WorkoutSetRepository;
import com.liftcode.liftcode_server.workout.validation.ExerciseLineup.Slot;
import com.liftcode.liftcode_server.workout.validation.ExerciseLineup;
import com.liftcode.liftcode_server.workout.validation.ExerciseSetList.Row;
import com.liftcode.liftcode_server.workout.validation.ExerciseSetList;
import jakarta.annotation.Nullable;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.WORKOUT;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.WORKOUT_EXERCISE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.WORKOUT_SET;

/**
 * Checks, for {@link SyncService}, the rules of each workout with its exercises and their sets, on the state an
 * operation would leave. A workout is checked as a whole, so an exercise's change and the changes to its sets are seen
 * together: an exercise swapped for one that measures something else can change its sets in the same operation.
 * <ul>
 *   <li>A program item has at most one workout.</li>
 *   <li>A workout has distinct exercise sort keys, at most {@link Workout#MAX_EXERCISES} exercises, and keeps the
 *       rules of {@link ExerciseLineup}.</li>
 *   <li>An exercise has distinct set sort keys, at most {@link WorkoutExercise#MAX_SETS} sets, keeps the rules of
 *       {@link ExerciseSetList}, and has only sets that fit what it measures ({@link WorkoutSet#misfit}).</li>
 * </ul>
 * Two devices can each keep these rules and break them together by changing different rows, so a broken rule is a
 * conflict on the other device's rows ({@link RuleConflicts}).
 */
@Component
@RequiredArgsConstructor
class WorkoutSyncRules implements SyncRules {

    private final WorkoutRepository workoutRepository;
    private final WorkoutExerciseRepository workoutExerciseRepository;
    private final WorkoutSetRepository workoutSetRepository;
    private final ExerciseCatalog exerciseCatalog;

    @Override
    public List<ResourceVersion> findConflicts(User user, List<ParsedChange> changes) {
        List<ResourceVersion> conflicts = new ArrayList<>(findItemsWithWorkout(user, changes));

        List<WorkoutExerciseChange> exerciseChanges = changesOf(changes, WorkoutExerciseChange.class);
        List<WorkoutSetChange> setChanges = changesOf(changes, WorkoutSetChange.class);
        if (exerciseChanges.isEmpty() && setChanges.isEmpty()) {
            return conflicts;
        }

        Touched touched = findTouched(user, exerciseChanges, setChanges);
        List<ResourceVersion> takenSortKeys = findTakenSortKeys(exerciseChanges, setChanges, touched);
        if (!takenSortKeys.isEmpty()) {
            conflicts.addAll(takenSortKeys);
            return conflicts;
        }

        WorkoutsAfter after = new WorkoutsAfter(touched);
        Set<UUID> changedWorkoutIds = new LinkedHashSet<>();
        Set<UUID> changedExerciseIds = new LinkedHashSet<>();
        for (WorkoutExerciseChange change : exerciseChanges) {
            UUID exerciseId = change.pushChange().resourceId();
            UUID workoutId = touched.workoutOfExercise().get(exerciseId);
            after.apply(change, workoutId);
            changedWorkoutIds.add(workoutId);
            changedExerciseIds.add(exerciseId);
        }
        for (WorkoutSetChange change : setChanges) {
            UUID exerciseId = touched.exerciseOfSet().get(change.pushChange().resourceId());
            // A set whose exercise the user does not have is rejected when it is applied.
            if (touched.workoutOfExercise().containsKey(exerciseId)) {
                after.apply(change, exerciseId);
                changedExerciseIds.add(exerciseId);
            }
        }
        for (WorkoutChange change : changesOf(changes, WorkoutChange.class)) {
            if (change instanceof WorkoutChange.Deletion deletion) {
                after.removeWorkout(deletion.pushChange().resourceId());
            }
        }

        RuleConflicts ruleConflicts = new RuleConflicts(changes);
        touched.storedExercises().forEach(
                exercise -> ruleConflicts.addStored(WORKOUT_EXERCISE, exercise.getId(), exercise.getVersion()));
        touched.storedSets().forEach(set -> ruleConflicts.addStored(WORKOUT_SET, set.getId(), set.getVersion()));
        for (UUID workoutId : changedWorkoutIds) {
            after.lineup(workoutId).ifPresent(lineup -> checkLineup(ruleConflicts, workoutId, lineup));
        }
        for (UUID exerciseId : changedExerciseIds) {
            Slot exercise = after.exercise(exerciseId, touched.workoutOfExercise().get(exerciseId));
            if (exercise != null) {
                checkSets(ruleConflicts, exercise, after.sets(exerciseId));
            }
        }
        conflicts.addAll(ruleConflicts.toList());
        return conflicts;
    }

    /**
     * A program item has at most one workout. Two devices can turn the same rest day into a workout day while offline,
     * so a create for an item that keeps a stored workout the operation does not change is a conflict on that workout.
     * An operation that gives an item two workouts by itself, such as renaming the item's workout and creating another
     * for the item, is rejected. A workout that the operation deletes no longer counts.
     */
    private List<ResourceVersion> findItemsWithWorkout(User user, List<ParsedChange> changes) {
        List<WorkoutChange> workoutChanges = changesOf(changes, WorkoutChange.class);
        Map<UUID, List<UUID>> workoutsByItem = new LinkedHashMap<>();
        for (WorkoutChange change : workoutChanges) {
            if (change instanceof WorkoutChange.Creation creation) {
                workoutsByItem.computeIfAbsent(creation.parsedValues().programItemId(), itemId -> new ArrayList<>())
                        .add(creation.pushChange().resourceId());
            }
        }
        if (workoutsByItem.isEmpty()) {
            return List.of();
        }

        Set<UUID> deletedIds = workoutChanges.stream()
                .filter(change -> change instanceof WorkoutChange.Deletion)
                .map(change -> change.pushChange().resourceId())
                .collect(Collectors.toSet());
        RuleConflicts ruleConflicts = new RuleConflicts(changes);
        for (Workout stored : workoutRepository.findAllForItems(user, workoutsByItem.keySet())) {
            if (!deletedIds.contains(stored.getId())) {
                ruleConflicts.addStored(WORKOUT, stored.getId(), stored.getVersion());
                workoutsByItem.get(stored.getProgramItem().getId()).add(stored.getId());
            }
        }
        workoutsByItem.forEach((itemId, workoutIds) -> {
            if (workoutIds.size() > 1) {
                ruleConflicts.add("Program item " + itemId + " has more than one workout", WORKOUT, workoutIds);
            }
        });
        return ruleConflicts.toList();
    }

    /**
     * The stored exercises and sets of the workouts an operation touches, the workout of each exercise the operation
     * names, and the exercise of each set it changes.
     */
    private record Touched(Map<UUID, UUID> workoutOfExercise, Map<UUID, UUID> exerciseOfSet,
                           List<WorkoutExercise> storedExercises, List<WorkoutSet> storedSets) {}

    /**
     * Finds the workouts the changes touch and reads their stored exercises and sets. A created row names its parent.
     * An updated or deleted row is stored, and its handler checked that the user has it.
     */
    private Touched findTouched(User user, List<WorkoutExerciseChange> exerciseChanges,
                                List<WorkoutSetChange> setChanges) {
        Map<UUID, UUID> workoutOfExercise = new HashMap<>();
        Set<UUID> exerciseIdsToFind = new HashSet<>();
        for (WorkoutExerciseChange change : exerciseChanges) {
            UUID exerciseId = change.pushChange().resourceId();
            if (change instanceof WorkoutExerciseChange.Creation creation) {
                workoutOfExercise.put(exerciseId, creation.parsedValues().workoutId());
            } else {
                exerciseIdsToFind.add(exerciseId);
            }
        }

        Map<UUID, UUID> exerciseOfSet = new HashMap<>();
        List<UUID> storedSetIds = new ArrayList<>();
        for (WorkoutSetChange change : setChanges) {
            UUID setId = change.pushChange().resourceId();
            if (change instanceof WorkoutSetChange.Creation creation) {
                exerciseOfSet.put(setId, creation.parsedValues().workoutExerciseId());
            } else {
                storedSetIds.add(setId);
            }
        }
        workoutSetRepository.findAllById(storedSetIds)
                .forEach(set -> exerciseOfSet.put(set.getId(), set.getWorkoutExercise().getId()));
        exerciseOfSet.values().stream()
                .filter(exerciseId -> !workoutOfExercise.containsKey(exerciseId))
                .forEach(exerciseIdsToFind::add);

        // A created set may name another user's exercise. Its stored sets must not reach the response.
        workoutExerciseRepository.findAllById(exerciseIdsToFind).stream()
                .filter(exercise -> exercise.getWorkout().getUser().getId().equals(user.getId()))
                .forEach(exercise -> workoutOfExercise.put(exercise.getId(), exercise.getWorkout().getId()));

        List<WorkoutExercise> storedExercises =
                workoutExerciseRepository.findAllInWorkouts(user, Set.copyOf(workoutOfExercise.values()));
        List<WorkoutSet> storedSets = storedExercises.isEmpty()
                ? List.of()
                : workoutSetRepository.findAllInExercises(user, storedExercises.stream().map(WorkoutExercise::getId).toList());
        return new Touched(workoutOfExercise, exerciseOfSet, storedExercises, storedSets);
    }

    /**
     * Returns the stored exercises in the same workout, and the stored sets in the same exercise, whose
     * {@code sortKey} a change in the operation also uses.
     * <p>
     * Two devices that add a row at the same position while offline can pick the same {@code sortKey}. The row that
     * reached the server first keeps it, and the later change is a conflict on that row.
     * <p>
     * Rows that the operation itself changes are not compared. A client picks a new {@code sortKey} between the keys
     * it already knows, so it never picks the key of a row it changes. Two of its own rows with one key fail at the
     * database's unique key.
     */
    private static List<ResourceVersion> findTakenSortKeys(List<WorkoutExerciseChange> exerciseChanges,
                                                           List<WorkoutSetChange> setChanges, Touched touched) {
        Set<UUID> changedIds = new HashSet<>();
        exerciseChanges.forEach(change -> changedIds.add(change.pushChange().resourceId()));
        setChanges.forEach(change -> changedIds.add(change.pushChange().resourceId()));

        List<ResourceVersion> conflicts = new ArrayList<>();
        for (WorkoutExerciseChange change : exerciseChanges) {
            String sortKey = switch (change) {
                case WorkoutExerciseChange.Creation creation -> creation.parsedValues().sortKey();
                case WorkoutExerciseChange.Update update -> update.parsedValues().sortKey();
                case WorkoutExerciseChange.Deletion deletion -> null;
            };
            UUID workoutId = touched.workoutOfExercise().get(change.pushChange().resourceId());
            touched.storedExercises().stream()
                    .filter(exercise -> sortKey != null
                            && !changedIds.contains(exercise.getId())
                            && exercise.getWorkout().getId().equals(workoutId)
                            && exercise.getSortKey().equals(sortKey))
                    .forEach(exercise -> conflicts.add(
                            new ResourceVersion(WORKOUT_EXERCISE, exercise.getId(), exercise.getVersion())));
        }
        for (WorkoutSetChange change : setChanges) {
            String sortKey = switch (change) {
                case WorkoutSetChange.Creation creation -> creation.parsedValues().sortKey();
                case WorkoutSetChange.Update update -> update.parsedValues().sortKey();
                case WorkoutSetChange.Deletion deletion -> null;
            };
            UUID exerciseId = touched.exerciseOfSet().get(change.pushChange().resourceId());
            touched.storedSets().stream()
                    .filter(set -> sortKey != null
                            && !changedIds.contains(set.getId())
                            && set.getWorkoutExercise().getId().equals(exerciseId)
                            && set.getSortKey().equals(sortKey))
                    .forEach(set -> conflicts.add(new ResourceVersion(WORKOUT_SET, set.getId(), set.getVersion())));
        }
        return conflicts;
    }

    /**
     * Two devices that each add exercises offline can together pass the limit, or add the same exercise. Moving an
     * exercise between a pair, or linking an exercise that another device linked, breaks a superset.
     */
    private static void checkLineup(RuleConflicts conflicts, UUID workoutId, ExerciseLineup lineup) {
        List<UUID> exerciseIds = lineup.exerciseIds();
        if (exerciseIds.size() > Workout.MAX_EXERCISES) {
            conflicts.add("Workout " + workoutId + " has more than " + Workout.MAX_EXERCISES + " exercises",
                    WORKOUT_EXERCISE, exerciseIds);
        }
        lineup.repeatedExercises().forEach((exerciseKey, repeatedIds) -> conflicts.add(
                "Exercise added to workout " + workoutId + " more than once: " + exerciseKey,
                WORKOUT_EXERCISE, repeatedIds));
        List<UUID> brokenLinks = lineup.brokenSupersetLinks();
        if (!brokenLinks.isEmpty()) {
            conflicts.add("Superset link broken in workout " + workoutId, WORKOUT_EXERCISE, brokenLinks);
        }
    }

    /**
     * Two devices that each add sets offline can together pass the limit. Adding a set inside a group, or to a group
     * that another device ended, breaks a drop or myo set group. A set added while another device swapped the
     * exercise may not fit what the exercise now measures.
     */
    private void checkSets(RuleConflicts conflicts, Slot exercise, List<SetAfter> sets) {
        UUID exerciseId = exercise.exerciseId();
        if (sets.size() > WorkoutExercise.MAX_SETS) {
            conflicts.add("Workout exercise " + exerciseId + " has more than " + WorkoutExercise.MAX_SETS + " sets",
                    WORKOUT_SET, sets.stream().map(SetAfter::setId).toList());
        }
        List<UUID> brokenGroups = new ExerciseSetList(sets.stream().map(SetAfter::row).toList()).brokenSetGroups();
        if (!brokenGroups.isEmpty()) {
            conflicts.add("Set group broken in workout exercise " + exerciseId, WORKOUT_SET, brokenGroups);
        }

        String exerciseKey = exercise.exerciseKey();
        TrackingType trackingType = exerciseCatalog.findTrackingType(exerciseKey)
                .orElseThrow(() -> new InvalidRequestException("Exercise not in the catalog: " + exerciseKey));
        boolean repsTargetOptional = exerciseCatalog.isRepsTargetOptional(exerciseKey);
        for (SetAfter set : sets) {
            String misfit = WorkoutSet.misfit(set.setType(), set.targets(), trackingType, repsTargetOptional);
            if (misfit != null) {
                conflicts.add(misfit + ": " + WORKOUT_SET + " " + set.setId(), List.of(
                        new ResourceKey(WORKOUT_SET, set.setId()),
                        new ResourceKey(WORKOUT_EXERCISE, exerciseId)));
            }
        }
    }

    private static <T> List<T> changesOf(List<ParsedChange> changes, Class<T> type) {
        return changes.stream().filter(type::isInstance).map(type::cast).toList();
    }

    /** A set as an operation would leave it. */
    private record SetAfter(UUID setId, @Nullable UUID parentSetId, String sortKey, SetType setType, Targets targets) {

        static SetAfter of(WorkoutSet set) {
            WorkoutSet parent = set.getParentWorkoutSet();
            return new SetAfter(set.getId(), parent != null ? parent.getId() : null, set.getSortKey(),
                    set.getSetType(), new Targets(set.getTargetRepsMin(), set.getTargetRepsMax(),
                    set.getTargetDurationSeconds(), set.getTargetDistance()));
        }

        Row row() {
            return new Row(setId, parentSetId, sortKey, setType);
        }
    }

    /** The touched workouts, with their exercises and sets as an operation would leave them. */
    private static final class WorkoutsAfter {

        private final Map<UUID, Map<UUID, Slot>> exercisesByWorkout = new LinkedHashMap<>();
        private final Map<UUID, Map<UUID, SetAfter>> setsByExercise = new LinkedHashMap<>();
        /** Sets that an earlier delete in the operation removed, with the group of a deleted first set. */
        private final Set<UUID> removedSetIds = new HashSet<>();

        WorkoutsAfter(Touched touched) {
            for (WorkoutExercise exercise : touched.storedExercises()) {
                exercisesByWorkout.computeIfAbsent(exercise.getWorkout().getId(), id -> new LinkedHashMap<>())
                        .put(exercise.getId(), Slot.of(exercise));
            }
            for (WorkoutSet set : touched.storedSets()) {
                setsByExercise.computeIfAbsent(set.getWorkoutExercise().getId(), id -> new LinkedHashMap<>())
                        .put(set.getId(), SetAfter.of(set));
            }
        }

        /** Deleting an exercise also deletes its sets, as the database does. */
        void apply(WorkoutExerciseChange change, UUID workoutId) {
            UUID exerciseId = change.pushChange().resourceId();
            Map<UUID, Slot> exercises = exercisesByWorkout.computeIfAbsent(workoutId, id -> new LinkedHashMap<>());
            switch (change) {
                case WorkoutExerciseChange.Creation creation -> {
                    var values = creation.parsedValues();
                    exercises.put(exerciseId,
                            new Slot(exerciseId, values.exerciseKey(), values.sortKey(), values.supersetWith()));
                }
                case WorkoutExerciseChange.Update update -> {
                    var values = update.parsedValues();
                    exercises.put(exerciseId,
                            new Slot(exerciseId, values.exerciseKey(), values.sortKey(), values.supersetWith()));
                }
                case WorkoutExerciseChange.Deletion deletion -> {
                    exercises.remove(exerciseId);
                    setsByExercise.remove(exerciseId);
                }
            }
        }

        /**
         * Deleting the first set of a group also deletes the sets that point to it, as the database does. A later
         * change to a removed set, or a create under a removed first set, is skipped when it is applied, so it
         * leaves the sets as they are.
         */
        void apply(WorkoutSetChange change, UUID exerciseId) {
            UUID setId = change.pushChange().resourceId();
            Map<UUID, SetAfter> sets = setsByExercise.computeIfAbsent(exerciseId, id -> new LinkedHashMap<>());
            switch (change) {
                case WorkoutSetChange.Creation creation -> {
                    var values = creation.parsedValues();
                    if (values.parentWorkoutSetId() != null && removedSetIds.contains(values.parentWorkoutSetId())) {
                        removedSetIds.add(setId);
                        return;
                    }
                    sets.put(setId, new SetAfter(setId, values.parentWorkoutSetId(), values.sortKey(),
                            values.setType(), values.targets()));
                }
                case WorkoutSetChange.Update update -> {
                    if (removedSetIds.contains(setId)) {
                        return;
                    }
                    var values = update.parsedValues();
                    sets.put(setId, new SetAfter(setId, values.parentWorkoutSetId(), values.sortKey(),
                            values.setType(), values.targets()));
                }
                case WorkoutSetChange.Deletion deletion -> {
                    removedSetIds.add(setId);
                    sets.remove(setId);
                    sets.values().removeIf(set -> {
                        boolean inGroup = setId.equals(set.parentSetId());
                        if (inGroup) {
                            removedSetIds.add(set.setId());
                        }
                        return inGroup;
                    });
                }
            }
        }

        /** Deleting a workout also deletes its exercises and sets, as the database does. */
        void removeWorkout(UUID workoutId) {
            Map<UUID, Slot> exercises = exercisesByWorkout.remove(workoutId);
            if (exercises != null) {
                exercises.keySet().forEach(setsByExercise::remove);
            }
        }

        Optional<ExerciseLineup> lineup(UUID workoutId) {
            Map<UUID, Slot> exercises = exercisesByWorkout.get(workoutId);
            return exercises == null
                    ? Optional.empty()
                    : Optional.of(new ExerciseLineup(exercises.values()));
        }

        @Nullable Slot exercise(UUID exerciseId, UUID workoutId) {
            Map<UUID, Slot> exercises = exercisesByWorkout.get(workoutId);
            return exercises == null ? null : exercises.get(exerciseId);
        }

        List<SetAfter> sets(UUID exerciseId) {
            return List.copyOf(setsByExercise.getOrDefault(exerciseId, Map.of()).values());
        }
    }
}
