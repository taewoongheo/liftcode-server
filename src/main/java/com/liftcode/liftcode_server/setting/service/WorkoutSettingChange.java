package com.liftcode.liftcode_server.setting.service;

import com.liftcode.liftcode_server.setting.domain.WorkoutSetting;
import com.liftcode.liftcode_server.sync.dto.push.PushChange;
import com.liftcode.liftcode_server.sync.service.ParsedChange;

/**
 * A pushed workout setting change that {@link WorkoutSettingSyncHandler#parse} has validated, with its values read
 * into a typed record.
 */
sealed interface WorkoutSettingChange extends ParsedChange {

    record Creation(PushChange pushChange, Values parsedValues) implements WorkoutSettingChange {}

    record Update(PushChange pushChange, Values parsedValues) implements WorkoutSettingChange {}

    record Deletion(PushChange pushChange) implements WorkoutSettingChange {}

    /**
     * A create and an update send every field. The fields are boxed so that a null one is caught, rather than read as
     * false.
     */
    record Values(Boolean rirTrackingEnabled, Boolean restTimerEnabled) {

        static Values of(WorkoutSetting setting) {
            return new Values(setting.isRirTrackingEnabled(), setting.isRestTimerEnabled());
        }
    }
}
