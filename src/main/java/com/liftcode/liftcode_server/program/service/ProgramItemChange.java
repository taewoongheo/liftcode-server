package com.liftcode.liftcode_server.program.service;

import com.liftcode.liftcode_server.sync.dto.push.PushChange;
import com.liftcode.liftcode_server.sync.service.ParsedChange;

import java.util.UUID;

/**
 * A pushed program item change that {@link ProgramItemSyncHandler#parse} has validated,
 * with its values read into a typed record. Only creates are supported so far.
 */
sealed interface ProgramItemChange extends ParsedChange {

    record Creation(PushChange pushChange, CreationValues parsedValues) implements ProgramItemChange {}

    record CreationValues(UUID programId, String sortKey) {}
}
