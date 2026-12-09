package com.liftcode.liftcode_server.program.service;

import com.liftcode.liftcode_server.sync.dto.push.PushChange;
import com.liftcode.liftcode_server.sync.service.ParsedChange;
import jakarta.annotation.Nullable;

import java.util.UUID;

/**
 * A pushed program item change that {@link ProgramItemSyncHandler#parse} has validated,
 * with its values read into a typed record.
 */
sealed interface ProgramItemChange extends ParsedChange {

    record Creation(PushChange pushChange, CreationValues parsedValues) implements ProgramItemChange {}

    record CreationValues(UUID programId, String sortKey) {}

    record Update(PushChange pushChange, UpdateValues parsedValues) implements ProgramItemChange {}

    /** An item cannot move to another program, so an update has no {@code programId}. */
    record UpdateValues(@Nullable String sortKey) {}

    record Deletion(PushChange pushChange) implements ProgramItemChange {}
}
