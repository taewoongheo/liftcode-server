package com.liftcode.liftcode_server.body.service;

import com.liftcode.liftcode_server.body.domain.MeasurementSetting;
import com.liftcode.liftcode_server.body.domain.MeasurementSetting.DistanceUnit;
import com.liftcode.liftcode_server.sync.dto.push.PushChange;
import com.liftcode.liftcode_server.sync.service.ParsedChange;

/**
 * A pushed measurement setting change that {@link MeasurementSettingSyncHandler#parse} has validated, with its values
 * read into a typed record.
 */
sealed interface MeasurementSettingChange extends ParsedChange {

    record Creation(PushChange pushChange, Values parsedValues) implements MeasurementSettingChange {}

    record Update(PushChange pushChange, Values parsedValues) implements MeasurementSettingChange {}

    record Deletion(PushChange pushChange) implements MeasurementSettingChange {}

    /** A create and an update send every field. */
    record Values(DistanceUnit distanceUnit) {

        static Values of(MeasurementSetting setting) {
            return new Values(setting.getDistanceUnit());
        }
    }
}
