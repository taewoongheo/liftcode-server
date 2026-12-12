package com.liftcode.liftcode_server.workout.service;

import com.liftcode.liftcode_server.sync.dto.push.PushChange;
import com.liftcode.liftcode_server.sync.service.ParsedChange;
import com.liftcode.liftcode_server.workout.domain.SetType;
import com.liftcode.liftcode_server.workout.domain.WorkoutSet;
import com.liftcode.liftcode_server.workout.domain.WorkoutSet.Targets;
import jakarta.annotation.Nullable;

import java.util.UUID;

/**
 * A pushed workout set change that {@link WorkoutSetSyncHandler#parse} has validated, with its values read into a
 * typed record.
 */
sealed interface WorkoutSetChange extends ParsedChange {

    record Creation(PushChange pushChange, CreationValues parsedValues) implements WorkoutSetChange {}

    /** A set without a parent is not in a group, or is the first set of one. */
    record CreationValues(
            UUID workoutExerciseId,
            @Nullable UUID parentWorkoutSetId,
            String sortKey,
            SetType setType,
            @Nullable Integer targetRepsMin,
            @Nullable Integer targetRepsMax,
            @Nullable Integer targetDurationSeconds,
            @Nullable Double targetDistance) {

        Targets targets() {
            return new Targets(targetRepsMin, targetRepsMax, targetDurationSeconds, targetDistance);
        }
    }

    record Update(PushChange pushChange, UpdateValues parsedValues) implements WorkoutSetChange {}

    /**
     * An update sends every field but {@code workoutExerciseId}, since a set cannot move to another exercise.
     * A parent or target sent as null clears it.
     */
    record UpdateValues(
            @Nullable UUID parentWorkoutSetId,
            String sortKey,
            SetType setType,
            @Nullable Integer targetRepsMin,
            @Nullable Integer targetRepsMax,
            @Nullable Integer targetDurationSeconds,
            @Nullable Double targetDistance) {

        static UpdateValues of(WorkoutSet set) {
            WorkoutSet parent = set.getParentWorkoutSet();
            return new UpdateValues(
                    parent != null ? parent.getId() : null,
                    set.getSortKey(),
                    set.getSetType(),
                    set.getTargetRepsMin(),
                    set.getTargetRepsMax(),
                    set.getTargetDurationSeconds(),
                    set.getTargetDistance());
        }

        Targets targets() {
            return new Targets(targetRepsMin, targetRepsMax, targetDurationSeconds, targetDistance);
        }
    }

    record Deletion(PushChange pushChange) implements WorkoutSetChange {}
}
