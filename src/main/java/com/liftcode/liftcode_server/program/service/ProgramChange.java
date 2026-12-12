package com.liftcode.liftcode_server.program.service;

import com.liftcode.liftcode_server.program.domain.Program;
import com.liftcode.liftcode_server.sync.dto.push.PushChange;
import com.liftcode.liftcode_server.sync.service.ParsedChange;

import java.time.Instant;

/**
 * A pushed program change that {@link ProgramSyncHandler#parse} has validated,
 * with its values read into a typed record.
 */
sealed interface ProgramChange extends ParsedChange {

    record Creation(PushChange pushChange, CreationValues parsedValues) implements ProgramChange {}

    record CreationValues(String name, Instant progressStartedAt) {}

    record Update(PushChange pushChange, UpdateValues parsedValues) implements ProgramChange {}

    /** An update sends every field, as a create does. */
    record UpdateValues(String name, Instant progressStartedAt) {

        static UpdateValues of(Program program) {
            return new UpdateValues(program.getName(), program.getProgressStartedAt());
        }
    }

    record Deletion(PushChange pushChange) implements ProgramChange {}
}
