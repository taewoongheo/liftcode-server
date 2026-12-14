package com.liftcode.liftcode_server.workout.dto;

import com.liftcode.liftcode_server.workout.domain.SetType;

import java.util.UUID;

public record WorkoutSetState(
        UUID workoutExerciseId,
        UUID parentWorkoutSetId,
        String sortKey,
        SetType setType,
        Integer targetRepsMin,
        Integer targetRepsMax,
        Integer targetDurationSeconds,
        Double targetDistance) {}
