package com.liftcode.liftcode_server.body.service;

import com.liftcode.liftcode_server.body.domain.BodyMeasurement;
import com.liftcode.liftcode_server.sync.dto.push.PushChange;
import com.liftcode.liftcode_server.sync.service.ParsedChange;
import jakarta.annotation.Nullable;

import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

/**
 * A pushed body measurement change that {@link BodyMeasurementSyncHandler#parse} has validated, with its values read
 * into a typed record.
 */
sealed interface BodyMeasurementChange extends ParsedChange {

    record Creation(PushChange pushChange, Values parsedValues) implements BodyMeasurementChange {}

    record Update(PushChange pushChange, Values parsedValues) implements BodyMeasurementChange {}

    record Deletion(PushChange pushChange) implements BodyMeasurementChange {}

    /**
     * A create and an update send every field, since every field of a measurement can change. {@code measuredOn} is
     * the user's local date of the measurement, which the server cannot derive from {@code measuredAt}.
     * <p>
     * The database keeps {@code measuredAt} to the microsecond, so a finer time is cut to it here. The recorded change,
     * the stored row, and a pull then show the same time, and a resent time compares equal to the stored one.
     */
    record Values(
            Instant measuredAt,
            LocalDate measuredOn,
            @Nullable Double weightKg,
            @Nullable Double bodyFatPercentage,
            @Nullable Double skeletalMuscleMassKg) {

        public Values {
            if (measuredAt != null) {
                measuredAt = measuredAt.truncatedTo(ChronoUnit.MICROS);
            }
        }

        static Values of(BodyMeasurement measurement) {
            return new Values(measurement.getMeasuredAt(), measurement.getMeasuredOn(), measurement.getWeightKg(),
                    measurement.getBodyFatPercentage(), measurement.getSkeletalMuscleMassKg());
        }
    }
}
