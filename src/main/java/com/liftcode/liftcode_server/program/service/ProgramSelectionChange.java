package com.liftcode.liftcode_server.program.service;

import com.liftcode.liftcode_server.program.domain.ProgramSelection;
import com.liftcode.liftcode_server.sync.dto.push.PushChange;
import com.liftcode.liftcode_server.sync.service.ParsedChange;
import jakarta.annotation.Nullable;

import java.util.UUID;

/**
 * A pushed program selection change that {@link ProgramSyncHandler#parse} has validated, with its values read into
 * a typed record.
 */
sealed interface ProgramSelectionChange extends ParsedChange {

    record Creation(PushChange pushChange, Values parsedValues) implements ProgramSelectionChange {}

    record Update(PushChange pushChange, Values parsedValues) implements ProgramSelectionChange {}

    /** The selected program, or null for none. */
    record Values(@Nullable UUID programId) {

        static Values of(ProgramSelection selection) {
            return new Values(selection.getProgram() == null ? null : selection.getProgram().getId());
        }
    }
}
