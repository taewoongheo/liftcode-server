package com.liftcode.liftcode_server.setting.dto;

/** The stored fields of a workout setting, returned as its pull state. */
public record WorkoutSettingState(boolean rirTrackingEnabled, boolean restTimerEnabled) {}
