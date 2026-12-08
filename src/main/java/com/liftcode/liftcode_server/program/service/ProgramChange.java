package com.liftcode.liftcode_server.program.service;

import com.liftcode.liftcode_server.sync.dto.push.PushChange;
import com.liftcode.liftcode_server.sync.service.ParsedChange;
import jakarta.annotation.Nullable;

import java.time.Instant;

/**
 * A pushed program change that {@link ProgramSyncHandler#parse} has validated,
 * with its values read into a typed record.
 */
sealed interface ProgramChange extends ParsedChange {

    record Creation(PushChange pushChange, CreationValues parsedValues) implements ProgramChange {}

    record CreationValues(String name, Instant progressStartedAt) {}

    record Update(PushChange pushChange, UpdateValues parsedValues) implements ProgramChange {}

    record UpdateValues(@Nullable String name, @Nullable Instant progressStartedAt) {}

    record Deletion(PushChange pushChange) implements ProgramChange {}
}
