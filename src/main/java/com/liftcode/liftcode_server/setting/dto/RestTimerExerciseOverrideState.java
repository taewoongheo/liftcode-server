package com.liftcode.liftcode_server.setting.dto;

import jakarta.annotation.Nullable;

/** The stored fields of a rest timer exercise override, returned as its pull state. A cleared duration is null. */
public record RestTimerExerciseOverrideState(String exerciseId, @Nullable Integer duration) {}
