package com.liftcode.liftcode_server.workout.service;

import com.liftcode.liftcode_server.common.util.FractionalIndex;
import com.liftcode.liftcode_server.exception.InvalidRequestException;
import com.liftcode.liftcode_server.exercise.domain.TrackingType;
import com.liftcode.liftcode_server.exercise.service.ExerciseCatalog;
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
import com.liftcode.liftcode_server.workout.domain.ExerciseSetList;
import com.liftcode.liftcode_server.workout.domain.ExerciseSetList.Row;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
 * Each exercise must keep the rules of {@link ExerciseSetList}, distinct sort keys, and at most
 * {@link WorkoutExercise#MAX_SETS} sets. Two devices can each follow these rules and break them together, by
 * changing different sets, so {@link #findConflicts} checks the state that the operation would leave, before
 * anything is applied, and a broken rule is a conflict on the other device's sets.
 * <p>
 * What a set may hold depends on what its exercise measures ({@link WorkoutSet#misfitFor}). An exercise's key never
 * changes, so only the operation's own set can break this, and the handler rejects it with 400 when it applies the
 * set.
 * <p>
 * Deleting an exercise deletes its sets, and deleting the first set of a group deletes the group, in the database
 * without a {@code DELETE} for each set. {@link SyncService} calls the handler inside its transaction.
 */
@Component
@RequiredArgsConstructor
class WorkoutSetSyncHandler implements SyncHandler {

    private final WorkoutSetRepository workoutSetRepository;
    private final WorkoutExerciseRepository workoutExerciseRepository;
    private final ExerciseCatalog exerciseCatalog;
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

    /** Checks each target on its own. Which targets a set needs depends on its exercise, checked when it is applied. */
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
        if (!conflicts.isEmpty()) {
            return conflicts;
        }
        return findBrokenRules(user, changes, existingSets);
    }

    /**
     * Checks the rules each exercise keeps, over the stored sets of the exercises the changes touch. Two devices can
     * break a rule together by changing different sets, so a broken rule is a conflict on the other device's sets.
     * An exercise created in the same operation has no stored sets.
     */
    private List<ResourceVersion> findBrokenRules(User user, List<ParsedChange> changes,
                                                  Map<UUID, WorkoutSet> existingSets) {
        Set<UUID> exerciseIds = changes.stream()
                .map(change -> exerciseIdOf(change, existingSets))
                .collect(Collectors.toSet());
        List<WorkoutSet> storedSets = workoutSetRepository.findAllInExercises(user, exerciseIds);

        List<ResourceVersion> takenSortKeys = findTakenSortKeys(changes, storedSets, existingSets);
        if (!takenSortKeys.isEmpty()) {
            return takenSortKeys;
        }

        RuleConflicts conflicts = new RuleConflicts(WORKOUT_SET, changes,
                storedSets.stream().collect(Collectors.toMap(WorkoutSet::getId, WorkoutSet::getVersion)));
        setListsAfter(changes, storedSets, existingSets).forEach((exerciseId, setList) -> {
            checkSetLimit(conflicts, exerciseId, setList);
            checkSetGroups(conflicts, exerciseId, setList);
        });
        return conflicts.toList();
    }

    /**
     * Returns the stored sets in the same exercise whose {@code sortKey} a change in the operation also uses.
     * <p>
     * Two devices that add a set at the same position while offline can pick the same {@code sortKey}. The set that
     * reached the server first keeps it, and the later change is a conflict on that set.
     * <p>
     * Sets that the operation itself changes are not compared. A client picks a new {@code sortKey} between the keys
     * it already knows, so it never picks the key of a set it changes.
     */
    private static List<ResourceVersion> findTakenSortKeys(List<ParsedChange> changes, List<WorkoutSet> storedSets,
                                                           Map<UUID, WorkoutSet> existingSets) {
        Set<UUID> changedIds = changes.stream().map(change -> change.pushChange().resourceId()).collect(Collectors.toSet());
        List<WorkoutSet> otherSets = storedSets.stream()
                .filter(set -> !changedIds.contains(set.getId()))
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
            UUID exerciseId = exerciseIdOf(change, existingSets);
            otherSets.stream()
                    .filter(set -> set.getWorkoutExercise().getId().equals(exerciseId) && set.getSortKey().equals(sortKey))
                    .forEach(set -> conflicts.add(new ResourceVersion(WORKOUT_SET, set.getId(), set.getVersion())));
        }
        return conflicts;
    }

    /** Two devices that each add sets offline can together pass the limit that each of them keeps. */
    private static void checkSetLimit(RuleConflicts conflicts, UUID exerciseId, ExerciseSetList setList) {
        List<UUID> setIds = setList.setIds();
        if (setIds.size() > WorkoutExercise.MAX_SETS) {
            conflicts.add("Workout exercise " + exerciseId + " has more than " + WorkoutExercise.MAX_SETS + " sets",
                    setIds);
        }
    }

    /** Adding a set inside a group, or a set to a group that another device ended, breaks a drop or myo set group. */
    private static void checkSetGroups(RuleConflicts conflicts, UUID exerciseId, ExerciseSetList setList) {
        List<UUID> broken = setList.brokenSetGroups();
        if (!broken.isEmpty()) {
            conflicts.add("Set group broken in workout exercise " + exerciseId, broken);
        }
    }

    /**
     * Returns each exercise the changes touch, with its sets as the operation would leave them. Deleting the first
     * set of a group also removes the sets that point to it, as the database does.
     */
    private static Map<UUID, ExerciseSetList> setListsAfter(List<ParsedChange> changes, List<WorkoutSet> storedSets,
                                                            Map<UUID, WorkoutSet> existingSets) {
        Map<UUID, Map<UUID, Row>> rowsByExercise = new LinkedHashMap<>();
        for (WorkoutSet set : storedSets) {
            rowsByExercise.computeIfAbsent(set.getWorkoutExercise().getId(), id -> new LinkedHashMap<>())
                    .put(set.getId(), Row.of(set));
        }

        for (ParsedChange change : changes) {
            UUID setId = change.pushChange().resourceId();
            Map<UUID, Row> rows = rowsByExercise.computeIfAbsent(
                    exerciseIdOf(change, existingSets), id -> new LinkedHashMap<>());
            switch (change) {
                case Creation creation -> {
                    CreationValues values = creation.parsedValues();
                    rows.put(setId, new Row(setId, values.parentWorkoutSetId(), values.sortKey(), values.setType()));
                }
                case Update update -> {
                    UpdateValues values = update.parsedValues();
                    rows.put(setId, new Row(setId, values.parentWorkoutSetId(), values.sortKey(), values.setType()));
                }
                case Deletion deletion -> {
                    rows.remove(setId);
                    rows.values().removeIf(row -> setId.equals(row.parentSetId()));
                }
                default -> throw new IllegalArgumentException(
                        "Not a workout set change: " + change.pushChange().resourceType());
            }
        }

        Map<UUID, ExerciseSetList> setLists = new LinkedHashMap<>();
        rowsByExercise.forEach((exerciseId, rows) -> setLists.put(exerciseId, new ExerciseSetList(rows.values())));
        return setLists;
    }

    /** A created set names its exercise. An updated or deleted one is stored, so its exercise is known. */
    private static UUID exerciseIdOf(ParsedChange change, Map<UUID, WorkoutSet> existingSets) {
        return change instanceof Creation creation
                ? creation.parsedValues().workoutExerciseId()
                : existingSets.get(change.pushChange().resourceId()).getWorkoutExercise().getId();
    }

    @Override
    public SyncChange apply(User user, ParsedChange change) {
        switch (change) {
            case Creation creation -> {
                PushChange pushChange = creation.pushChange();
                CreationValues parsedValues = creation.parsedValues();

                WorkoutExercise exercise = findOwnedExercise(user, parsedValues.workoutExerciseId());
                WorkoutSet set = new WorkoutSet(
                        pushChange.resourceId(),
                        exercise,
                        findParent(parsedValues.parentWorkoutSetId()),
                        parsedValues.sortKey(),
                        parsedValues.setType(),
                        parsedValues.targets());
                requireFitsExercise(set, exercise);
                workoutSetRepository.save(set);

                return new SyncChange(
                        pushChange.resourceType(),
                        pushChange.resourceId(),
                        pushChange.changeKind(),
                        set.getVersion(),
                        valuesReader.toValues(parsedValues));
            }
            case Update update -> {
                PushChange pushChange = update.pushChange();
                UpdateValues parsedValues = update.parsedValues();

                WorkoutSet set = workoutSetRepository.findById(pushChange.resourceId())
                        .orElseThrow(() -> new InvalidRequestException(
                                "Workout set not found: " + pushChange.resourceId()));

                UpdateValues storedValues = UpdateValues.of(set);
                set.changeParentWorkoutSet(findParent(parsedValues.parentWorkoutSetId()));
                set.changeSortKey(parsedValues.sortKey());
                set.changeSetType(parsedValues.setType());
                set.changeTargets(parsedValues.targets());
                requireFitsExercise(set, set.getWorkoutExercise());
                // The version is incremented at flush, and unchanged values leave it as it was.
                workoutSetRepository.flush();

                return new SyncChange(
                        pushChange.resourceType(),
                        pushChange.resourceId(),
                        pushChange.changeKind(),
                        set.getVersion(),
                        valuesReader.toChangedValues(storedValues, parsedValues));
            }
            case Deletion deletion -> {
                PushChange pushChange = deletion.pushChange();
                workoutSetRepository.deleteById(pushChange.resourceId());

                return new SyncChange(
                        pushChange.resourceType(),
                        pushChange.resourceId(),
                        pushChange.changeKind(),
                        pushChange.baseVersion() + 1,
                        null);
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
     * Returns the parent set, which {@link #findConflicts} found in the same exercise. A parent created later in the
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

    /** The exercise's key never changes, so a set that does not fit it is the operation's own mistake. */
    private void requireFitsExercise(WorkoutSet set, WorkoutExercise exercise) {
        String exerciseKey = exercise.getExerciseKey();
        TrackingType trackingType = exerciseCatalog.findTrackingType(exerciseKey)
                .orElseThrow(() -> new InvalidRequestException("Exercise not in the catalog: " + exerciseKey));
        String misfit = set.misfitFor(trackingType, exerciseCatalog.isRepsTargetOptional(exerciseKey));
        if (misfit != null) {
            throw new InvalidRequestException(misfit + ": " + WORKOUT_SET + " " + set.getId());
        }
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
