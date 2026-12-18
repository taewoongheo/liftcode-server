package com.liftcode.liftcode_server.log.service;

import com.liftcode.liftcode_server.exception.InvalidRequestException;
import com.liftcode.liftcode_server.exercise.service.ExerciseCatalog;
import com.liftcode.liftcode_server.log.domain.ExerciseLog;
import com.liftcode.liftcode_server.log.domain.SetLog;
import com.liftcode.liftcode_server.log.domain.TrainingLog;
import com.liftcode.liftcode_server.log.domain.TrainingLog.ProgramSnapshot;
import com.liftcode.liftcode_server.log.domain.WorkoutLog;
import com.liftcode.liftcode_server.log.dto.WorkoutLogState;
import com.liftcode.liftcode_server.log.dto.WorkoutLogState.ExerciseState;
import com.liftcode.liftcode_server.log.dto.WorkoutLogState.SetState;
import com.liftcode.liftcode_server.log.repository.ExerciseLogRepository;
import com.liftcode.liftcode_server.log.repository.SetLogRepository;
import com.liftcode.liftcode_server.log.repository.TrainingLogRepository;
import com.liftcode.liftcode_server.log.service.WorkoutLogChange.Creation;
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
import com.liftcode.liftcode_server.warmup.domain.WarmupScheme;
import com.liftcode.liftcode_server.workout.domain.SetType;
import com.liftcode.liftcode_server.workout.domain.Workout;
import com.liftcode.liftcode_server.workout.domain.WorkoutExercise;
import jakarta.annotation.Nullable;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.CREATE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.WORKOUT_LOG;

/**
 * Handles {@code WORKOUT_LOG} for sync. A log is created once, with its exercises and sets, when the user completes a
 * workout, and is never changed or deleted, so the handler takes only creates. The exercises and sets are part of the
 * log, not resources of their own: a later change can name only the log, which a create cannot make again.
 * <p>
 * A log has no version, since nothing changes it. Sync still reports one, which is always {@value #VERSION}.
 */
@Component
@RequiredArgsConstructor
class WorkoutLogSyncHandler implements SyncHandler {

    /** The version sync reports for every log. */
    static final int VERSION = 0;

    static final int MAX_REPS = 9_999;
    static final int MAX_RIR = 5;

    private final TrainingLogRepository trainingLogRepository;
    private final ExerciseLogRepository exerciseLogRepository;
    private final SetLogRepository setLogRepository;
    private final ExerciseCatalog exerciseCatalog;
    private final SyncValuesReader valuesReader;
    private final EntityManager entityManager;

    @Override
    public SyncResourceType resourceType() {
        return WORKOUT_LOG;
    }

    @Override
    public WorkoutLogChange parse(PushChange pushChange) {
        if (pushChange.changeKind() != CREATE) {
            throw new InvalidRequestException(
                    "Unsupported change: " + pushChange.resourceType() + " " + pushChange.changeKind());
        }
        if (pushChange.baseVersion() != null) {
            throw new InvalidRequestException(
                    "A create must not have a base version: " + pushChange.resourceType() + " " + pushChange.resourceId());
        }
        WorkoutLogState values = valuesReader.readAll(pushChange.values(), WorkoutLogState.class);
        return new Creation(pushChange, checkValues(values));
    }

    /**
     * Checks the log as the database would, so an invalid log returns 400 instead of failing on a constraint, and
     * returns it with its names trimmed. Exercises must be in the catalog. Every exercise and set ID is used once, and
     * a set's parent is an earlier set of the same exercise.
     * A log holds no more than a workout may: {@link Workout#MAX_EXERCISES} exercises, and
     * {@link WorkoutExercise#MAX_SETS} sets in each exercise besides its warm-ups. The app's session keeps the same
     * limits, because a session's changes can update the program. Warm-ups never reach the program, so they have their
     * own limit, as many as one warm-up scheme may have ({@link WarmupScheme#MAX_STEPS}).
     */
    private WorkoutLogState checkValues(WorkoutLogState values) {
        String workoutName = LogValueChecks.trimName(values.workoutNameSnapshot(), "workoutNameSnapshot", Workout.MAX_NAME_LENGTH);
        if (values.completedAt().isBefore(values.startedAt())) {
            throw new InvalidRequestException("Field 'completedAt' must not be before 'startedAt'");
        }
        if (values.durationSeconds() < 0) {
            throw new InvalidRequestException("Field 'durationSeconds' must be 0 or more");
        }
        if (values.notes().codePointCount(0, values.notes().length()) > WorkoutLog.MAX_NOTES_LENGTH) {
            throw new InvalidRequestException(
                    "Field 'notes' must be at most %d characters long".formatted(WorkoutLog.MAX_NOTES_LENGTH));
        }

        String programName = checkProgramSnapshot(values);

        if (values.exerciseList().size() > Workout.MAX_EXERCISES) {
            throw new InvalidRequestException(
                    "Field 'exerciseList' must have at most %d exercises".formatted(Workout.MAX_EXERCISES));
        }
        Set<UUID> exerciseIds = new HashSet<>();
        Set<UUID> setIds = new HashSet<>();
        for (ExerciseState exercise : values.exerciseList()) {
            checkExercise(exercise, exerciseIds, setIds);
        }

        return new WorkoutLogState(
                values.sourceWorkoutId(), workoutName, values.startedAt(), values.completedAt(),
                values.durationSeconds(), values.notes(),
                values.programId(), values.programItemId(), programName, values.itemPositionSnapshot(),
                values.exerciseList());
    }

    /** Checks that the program fields come together, and returns the trimmed program name. */
    private static @Nullable String checkProgramSnapshot(WorkoutLogState values) {
        long sent = Stream.of(values.programId(), values.programItemId(), values.programNameSnapshot(),
                values.itemPositionSnapshot()).filter(Objects::nonNull).count();
        if (sent == 0) {
            return null;
        }
        if (sent < 4) {
            throw new InvalidRequestException(
                    "Fields 'programId', 'programItemId', 'programNameSnapshot' and 'itemPositionSnapshot' must be sent "
                            + "together or all be null");
        }
        return LogValueChecks.checkProgramSnapshot(values.programNameSnapshot(), values.itemPositionSnapshot());
    }

    private void checkExercise(ExerciseState exercise, Set<UUID> exerciseIds, Set<UUID> setIds) {
        if (exercise == null || exercise.id() == null || exercise.exerciseKey() == null
                || exercise.trackingType() == null || exercise.supersetWithNext() == null || exercise.setList() == null) {
            throw new InvalidRequestException("Missing or invalid value for field 'exerciseList'");
        }
        if (!exerciseIds.add(exercise.id())) {
            throw new InvalidRequestException("Duplicate ID in field 'exerciseList': " + exercise.id());
        }
        if (exerciseCatalog.findTrackingType(exercise.exerciseKey()).isEmpty()) {
            throw new InvalidRequestException("Exercise not in the catalog: " + exercise.exerciseKey());
        }

        Set<UUID> earlierSets = new HashSet<>();
        for (SetState set : exercise.setList()) {
            if (set == null || set.id() == null || set.setType() == null || set.actualWeightUnit() == null) {
                throw new InvalidRequestException("Missing or invalid value for field 'setList'");
            }
            if (!setIds.add(set.id())) {
                throw new InvalidRequestException("Duplicate ID in field 'setList': " + set.id());
            }
            if (set.parentSetLogId() != null && !earlierSets.contains(set.parentSetLogId())) {
                throw new InvalidRequestException(
                        "Set %s must point to an earlier set of its exercise: %s".formatted(set.id(), set.parentSetLogId()));
            }
            if (!isValidSet(set)) {
                throw new InvalidRequestException("Field 'setList' has an invalid value in set " + set.id());
            }
            earlierSets.add(set.id());
        }
        long warmups = exercise.setList().stream().filter(set -> set.setType() == SetType.WARMUP).count();
        if (exercise.setList().size() - warmups > WorkoutExercise.MAX_SETS) {
            throw new InvalidRequestException("Exercise %s must have at most %d sets besides its warm-ups"
                    .formatted(exercise.id(), WorkoutExercise.MAX_SETS));
        }
        if (warmups > WarmupScheme.MAX_STEPS) {
            throw new InvalidRequestException("Exercise %s must have at most %d warm-up sets"
                    .formatted(exercise.id(), WarmupScheme.MAX_STEPS));
        }
    }

    private static boolean isValidSet(SetState set) {
        return isNonNegative(set.actualWeight())
                && isNonNegative(set.actualDistance())
                && (set.actualReps() == null || (set.actualReps() >= 1 && set.actualReps() <= MAX_REPS))
                && (set.actualRir() == null || (set.actualRir() >= 0 && set.actualRir() <= MAX_RIR))
                && (set.actualDurationSeconds() == null || set.actualDurationSeconds() >= 0);
    }

    private static boolean isNonNegative(@Nullable Double value) {
        return value == null || (Double.isFinite(value) && value >= 0);
    }

    /**
     * Returns a conflict for each log that is already stored, as for any create of an existing resource. A device
     * that never received the response to its create sends it again with the same operation ID, which returns the
     * stored result before this check. Rejects the ID of a rest log, and an exercise or set ID that another log
     * already uses.
     */
    @Override
    public List<ResourceVersion> findConflicts(User user, List<ParsedChange> changes) {
        List<UUID> logIds = changes.stream().map(change -> change.pushChange().resourceId()).toList();
        Map<UUID, TrainingLog> storedLogs = trainingLogRepository.findAllById(logIds).stream()
                .collect(Collectors.toMap(TrainingLog::getId, Function.identity()));

        List<ResourceVersion> conflicts = new ArrayList<>();
        List<WorkoutLogState> newLogs = new ArrayList<>();
        for (ParsedChange change : changes) {
            UUID logId = change.pushChange().resourceId();
            TrainingLog stored = storedLogs.get(logId);
            if (stored == null) {
                newLogs.add(((Creation) change).parsedValues());
                continue;
            }
            if (!stored.getUser().getId().equals(user.getId())) {
                throw new InvalidRequestException("Resource belongs to another user: " + WORKOUT_LOG + " " + logId);
            }
            if (!(stored instanceof WorkoutLog)) {
                throw new InvalidRequestException("The ID is already used by a rest log: " + logId);
            }
            conflicts.add(new ResourceVersion(WORKOUT_LOG, logId, VERSION));
        }
        requireUnusedChildIds(newLogs);
        return conflicts;
    }

    private void requireUnusedChildIds(List<WorkoutLogState> logs) {
        Set<UUID> exerciseIds = new HashSet<>();
        Set<UUID> setIds = new HashSet<>();
        for (WorkoutLogState log : logs) {
            for (ExerciseState exercise : log.exerciseList()) {
                if (!exerciseIds.add(exercise.id())) {
                    throw new InvalidRequestException("Duplicate exercise log ID in operation: " + exercise.id());
                }
                for (SetState set : exercise.setList()) {
                    if (!setIds.add(set.id())) {
                        throw new InvalidRequestException("Duplicate set log ID in operation: " + set.id());
                    }
                }
            }
        }
        if (!exerciseIds.isEmpty() && exerciseLogRepository.existsByIdIn(exerciseIds)) {
            throw new InvalidRequestException("An exercise log ID is already used by another log");
        }
        if (!setIds.isEmpty() && setLogRepository.existsByIdIn(setIds)) {
            throw new InvalidRequestException("A set log ID is already used by another log");
        }
    }

    @Override
    public Optional<SyncChange> apply(User user, ParsedChange change, StoredParents storedParents) {
        if (!(change instanceof Creation creation)) {
            throw new IllegalArgumentException("Not a workout log change: " + change.pushChange().resourceType());
        }
        PushChange pushChange = creation.pushChange();
        WorkoutLogState values = creation.parsedValues();

        ProgramSnapshot programSnapshot = values.programId() == null ? null : new ProgramSnapshot(
                values.programId(), values.programItemId(), values.programNameSnapshot(), values.itemPositionSnapshot());
        WorkoutLog log = new WorkoutLog(pushChange.resourceId(), user, values.startedAt(), values.completedAt(),
                programSnapshot, values.sourceWorkoutId(), values.workoutNameSnapshot(), values.durationSeconds(),
                values.notes());
        for (ExerciseState exerciseValues : values.exerciseList()) {
            ExerciseLog exercise = new ExerciseLog(exerciseValues.id(), log, exerciseValues.exerciseKey(),
                    exerciseValues.trackingType(), exerciseValues.supersetWithNext());
            Map<UUID, SetLog> setsById = new HashMap<>();
            for (SetState setValues : exerciseValues.setList()) {
                SetLog set = new SetLog(setValues.id(), exercise, setsById.get(setValues.parentSetLogId()),
                        setValues.setType(), setValues.actualWeight(), setValues.actualWeightUnit(),
                        setValues.actualReps(), setValues.actualRir(), setValues.actualDurationSeconds(),
                        setValues.actualDistance());
                setsById.put(set.getId(), set);
            }
        }
        // persist, not save: an entity with an assigned ID and no version looks stored to save, which would merge it.
        entityManager.persist(log);

        return Optional.of(new SyncChange(
                pushChange.resourceType(),
                pushChange.resourceId(),
                pushChange.changeKind(),
                VERSION,
                valuesReader.toValues(values)));
    }

    @Override
    public List<UUID> findIds(User user) {
        return trainingLogRepository.findWorkoutLogIds(user);
    }

    @Override
    public List<PullResource> readStates(User user, List<UUID> resourceIds) {
        // The IDs come from this user's change log, but another user may have created the same random ID.
        List<WorkoutLog> logs = trainingLogRepository.findWorkoutLogs(user, resourceIds);
        if (logs.isEmpty()) {
            return List.of();
        }
        List<UUID> logIds = logs.stream().map(WorkoutLog::getId).toList();
        Map<UUID, List<ExerciseLog>> exercisesByLog = exerciseLogRepository.findAllInLogs(logIds).stream()
                .collect(Collectors.groupingBy(exercise -> exercise.getWorkoutLog().getId()));
        Map<UUID, List<SetLog>> setsByExercise = setLogRepository.findAllInLogs(logIds).stream()
                .collect(Collectors.groupingBy(set -> set.getExerciseLog().getId()));

        return logs.stream()
                .map(log -> PullResource.existing(
                        WORKOUT_LOG,
                        log.getId(),
                        VERSION,
                        WorkoutLogState.of(log, exercisesByLog.getOrDefault(log.getId(), List.of()), setsByExercise)))
                .toList();
    }
}
