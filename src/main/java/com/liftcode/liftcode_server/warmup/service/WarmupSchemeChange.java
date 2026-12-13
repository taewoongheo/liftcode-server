package com.liftcode.liftcode_server.warmup.service;

import com.liftcode.liftcode_server.sync.dto.push.PushChange;
import com.liftcode.liftcode_server.sync.service.ParsedChange;
import com.liftcode.liftcode_server.warmup.domain.WarmupScheme;

import java.util.List;

/**
 * A pushed warmup scheme change that {@link WarmupSchemeSyncHandler#parse} has validated, with its values read into a
 * typed record. Resetting a scheme is a delete.
 */
sealed interface WarmupSchemeChange extends ParsedChange {

    record Creation(PushChange pushChange, CreationValues parsedValues) implements WarmupSchemeChange {}

    record CreationValues(String exerciseKey, List<WarmupStepValues> steps) {}

    record Update(PushChange pushChange, UpdateValues parsedValues) implements WarmupSchemeChange {}

    /** The exercise key identifies the scheme and never changes, so an update sends only the steps. */
    record UpdateValues(List<WarmupStepValues> steps) {

        static UpdateValues of(WarmupScheme scheme) {
            return new UpdateValues(WarmupStepValues.of(scheme.getSteps()));
        }
    }

    record Deletion(PushChange pushChange) implements WarmupSchemeChange {}
}
