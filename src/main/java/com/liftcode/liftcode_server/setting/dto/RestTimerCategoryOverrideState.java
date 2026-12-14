package com.liftcode.liftcode_server.setting.dto;

import com.liftcode.liftcode_server.setting.domain.RestTimerCategory;
import jakarta.annotation.Nullable;

/** The stored fields of a rest timer category override, returned as its pull state. A cleared duration is null. */
public record RestTimerCategoryOverrideState(RestTimerCategory category, @Nullable Integer duration) {}
