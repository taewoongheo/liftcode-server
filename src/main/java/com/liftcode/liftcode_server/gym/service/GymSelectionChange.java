package com.liftcode.liftcode_server.gym.service;

import com.liftcode.liftcode_server.gym.domain.GymSelection;
import com.liftcode.liftcode_server.sync.dto.push.PushChange;
import com.liftcode.liftcode_server.sync.service.ParsedChange;
import jakarta.annotation.Nullable;

import java.util.UUID;

/**
 * A pushed gym selection change that {@link GymSyncHandler#parse} has validated, with its values read into
 * a typed record.
 */
sealed interface GymSelectionChange extends ParsedChange {

    record Creation(PushChange pushChange, Values parsedValues) implements GymSelectionChange {}

    record Update(PushChange pushChange, Values parsedValues) implements GymSelectionChange {}

    /** The selected gym, or null for none. */
    record Values(@Nullable UUID gymId) {

        static Values of(GymSelection selection) {
            return new Values(selection.getGym() == null ? null : selection.getGym().getId());
        }
    }
}
