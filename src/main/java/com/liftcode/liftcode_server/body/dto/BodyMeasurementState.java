package com.liftcode.liftcode_server.body.dto;

import jakarta.annotation.Nullable;

import java.time.Instant;
import java.time.LocalDate;

/** The stored fields of a body measurement, returned as its pull state. At least one value is set. */
public record BodyMeasurementState(
        Instant measuredAt,
        LocalDate measuredOn,
        @Nullable Double weightKg,
        @Nullable Double bodyFatPercentage,
        @Nullable Double skeletalMuscleMassKg) {}
