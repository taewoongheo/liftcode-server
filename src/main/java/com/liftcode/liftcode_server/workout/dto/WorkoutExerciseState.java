package com.liftcode.liftcode_server.workout.dto;

import java.util.UUID;

public record WorkoutExerciseState(UUID workoutId, String exerciseKey, String sortKey, boolean supersetWithNext) {}
