package com.liftcode.liftcode_server.setting.service;

import com.liftcode.liftcode_server.setting.domain.RestTimerExerciseOverride;
import com.liftcode.liftcode_server.sync.dto.push.PushChange;
import com.liftcode.liftcode_server.sync.service.ParsedChange;
import jakarta.annotation.Nullable;

/**
 * A pushed rest timer exercise override change that {@link RestTimerExerciseOverrideSyncHandler#parse} has validated,
 * with its values read into a typed record.
 */
sealed interface RestTimerExerciseOverrideChange extends ParsedChange {

    record Creation(PushChange pushChange, CreationValues parsedValues) implements RestTimerExerciseOverrideChange {}

    /** A create may have a null duration, when the user clears the override before it reaches the server. */
    record CreationValues(String exerciseId, @Nullable Integer duration) {}

    record Update(PushChange pushChange, UpdateValues parsedValues) implements RestTimerExerciseOverrideChange {}

    /** The exercise identifies the override and never changes, so an update sends only the duration. */
    record UpdateValues(@Nullable Integer duration) {

        static UpdateValues of(RestTimerExerciseOverride override) {
            return new UpdateValues(override.getDuration());
        }
    }

    record Deletion(PushChange pushChange) implements RestTimerExerciseOverrideChange {}
}
