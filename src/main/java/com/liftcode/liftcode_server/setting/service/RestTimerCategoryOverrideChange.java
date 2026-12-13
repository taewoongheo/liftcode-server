package com.liftcode.liftcode_server.setting.service;

import com.liftcode.liftcode_server.setting.domain.RestTimerCategory;
import com.liftcode.liftcode_server.setting.domain.RestTimerCategoryOverride;
import com.liftcode.liftcode_server.sync.dto.push.PushChange;
import com.liftcode.liftcode_server.sync.service.ParsedChange;
import jakarta.annotation.Nullable;

/**
 * A pushed rest timer category override change that {@link RestTimerCategoryOverrideSyncHandler#parse} has validated,
 * with its values read into a typed record.
 */
sealed interface RestTimerCategoryOverrideChange extends ParsedChange {

    record Creation(PushChange pushChange, CreationValues parsedValues) implements RestTimerCategoryOverrideChange {}

    /** A create may have a null duration, when the user clears the override before it reaches the server. */
    record CreationValues(RestTimerCategory category, @Nullable Integer duration) {}

    record Update(PushChange pushChange, UpdateValues parsedValues) implements RestTimerCategoryOverrideChange {}

    /** The category identifies the override and never changes, so an update sends only the duration. */
    record UpdateValues(@Nullable Integer duration) {

        static UpdateValues of(RestTimerCategoryOverride override) {
            return new UpdateValues(override.getDuration());
        }
    }

    record Deletion(PushChange pushChange) implements RestTimerCategoryOverrideChange {}
}
