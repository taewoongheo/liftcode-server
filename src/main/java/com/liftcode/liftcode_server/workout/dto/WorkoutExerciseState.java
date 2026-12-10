package com.liftcode.liftcode_server.workout.dto;

import com.liftcode.liftcode_server.workout.domain.SupersetPartner;

import java.util.UUID;

public record WorkoutExerciseState(UUID workoutId, String exerciseKey, String sortKey, SupersetPartner supersetWith) {}
