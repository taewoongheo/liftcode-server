package com.liftcode.liftcode_server.body.dto;

import com.liftcode.liftcode_server.body.domain.UserBodyProfile.Sex;
import jakarta.annotation.Nullable;

/** The stored fields of a body profile, returned as its pull state. All are null for a profile not filled in. */
public record UserBodyProfileState(
        @Nullable Sex sex,
        @Nullable Integer birthYear,
        @Nullable Double heightCm,
        @Nullable Double weightKg) {}
