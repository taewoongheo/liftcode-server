package com.liftcode.liftcode_server.warmup.service;

import com.liftcode.liftcode_server.sync.dto.push.PushChange;
import com.liftcode.liftcode_server.sync.service.ParsedChange;
import com.liftcode.liftcode_server.warmup.domain.WarmupDefaultScheme;

import java.util.List;

/**
 * A pushed default warmup scheme change that {@link WarmupDefaultSchemeSyncHandler#parse} has validated, with its
 * values read into a typed record. Resetting the default is a delete.
 */
sealed interface WarmupDefaultSchemeChange extends ParsedChange {

    record Creation(PushChange pushChange, Values parsedValues) implements WarmupDefaultSchemeChange {}

    record Update(PushChange pushChange, Values parsedValues) implements WarmupDefaultSchemeChange {}

    record Deletion(PushChange pushChange) implements WarmupDefaultSchemeChange {}

    /** A create and an update both send the steps. */
    record Values(List<WarmupStepValues> steps) {

        static Values of(WarmupDefaultScheme scheme) {
            return new Values(WarmupStepValues.of(scheme.getSteps()));
        }
    }
}
