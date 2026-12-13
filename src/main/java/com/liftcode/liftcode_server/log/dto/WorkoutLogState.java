package com.liftcode.liftcode_server.log.dto;

import com.liftcode.liftcode_server.common.domain.WeightUnit;
import com.liftcode.liftcode_server.exercise.domain.TrackingType;
import com.liftcode.liftcode_server.log.domain.ExerciseLog;
import com.liftcode.liftcode_server.log.domain.SetLog;
import com.liftcode.liftcode_server.log.domain.WorkoutLog;
import com.liftcode.liftcode_server.workout.domain.SetType;
import jakarta.annotation.Nullable;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * A workout log as a create sends it and as pull returns it: a log never changes, so the two are the same. The
 * exercises and sets are in order. The four program fields are all null for a workout outside a program.
 * <p>
 * Nested fields are boxed so that the handler can tell a missing field from a default value.
 */
public record WorkoutLogState(
        UUID sourceWorkoutId,
        String workoutNameSnapshot,
        Instant startedAt,
        Instant completedAt,
        Integer durationSeconds,
        String notes,
        @Nullable UUID programId,
        @Nullable UUID programItemId,
        @Nullable String programNameSnapshot,
        @Nullable Integer itemPositionSnapshot,
        List<ExerciseState> exerciseList) {

    public record ExerciseState(
            UUID id,
            String exerciseKey,
            TrackingType trackingType,
            Boolean supersetWithNext,
            List<SetState> setList) {}

    public record SetState(
            UUID id,
            @Nullable UUID parentSetLogId,
            SetType setType,
            @Nullable Double actualWeight,
            WeightUnit actualWeightUnit,
            @Nullable Integer actualReps,
            @Nullable Integer actualRir,
            @Nullable Integer actualDurationSeconds,
            @Nullable Double actualDistance) {}

    /** Builds the state from a stored log, its exercises in order, and each exercise's sets in order. */
    public static WorkoutLogState of(WorkoutLog log, List<ExerciseLog> exercises, Map<UUID, List<SetLog>> setsByExercise) {
        List<ExerciseState> exerciseList = exercises.stream()
                .map(exercise -> new ExerciseState(
                        exercise.getId(),
                        exercise.getExerciseKey(),
                        exercise.getTrackingType(),
                        exercise.isSupersetWithNext(),
                        setsByExercise.getOrDefault(exercise.getId(), List.of()).stream()
                                .map(WorkoutLogState::setState)
                                .toList()))
                .toList();
        return new WorkoutLogState(
                log.getSourceWorkoutId(),
                log.getWorkoutNameSnapshot(),
                log.getStartedAt(),
                log.getCompletedAt(),
                log.getDurationSeconds(),
                log.getNotes(),
                log.getProgramId(),
                log.getProgramItemId(),
                log.getProgramNameSnapshot(),
                log.getItemPositionSnapshot(),
                exerciseList);
    }

    private static SetState setState(SetLog set) {
        // The parent's ID comes from the foreign key, without loading the parent.
        UUID parentId = set.getParentSetLog() == null ? null : set.getParentSetLog().getId();
        return new SetState(
                set.getId(),
                parentId,
                set.getSetType(),
                set.getActualWeight(),
                set.getActualWeightUnit(),
                set.getActualReps(),
                set.getActualRir(),
                set.getActualDurationSeconds(),
                set.getActualDistance());
    }
}
