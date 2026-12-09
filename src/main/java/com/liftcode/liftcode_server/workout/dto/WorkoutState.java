package com.liftcode.liftcode_server.workout.dto;

import java.util.UUID;

/** The stored fields of a workout, returned as its pull state. */
public record WorkoutState(UUID programItemId, String name) {}
