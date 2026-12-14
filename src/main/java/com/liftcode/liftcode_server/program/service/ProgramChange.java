package com.liftcode.liftcode_server.program.service;

import com.liftcode.liftcode_server.program.domain.Program;
import com.liftcode.liftcode_server.sync.dto.push.PushChange;
import com.liftcode.liftcode_server.sync.service.ParsedChange;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

/**
 * A pushed program change that {@link ProgramSyncHandler#parse} has validated,
 * with its values read into a typed record.
 */
sealed interface ProgramChange extends ParsedChange {

    record Creation(PushChange pushChange, CreationValues parsedValues) implements ProgramChange {}

    /**
     * The database keeps {@code progressStartedAt} to the microsecond, so a finer time is cut to it here, as in
     * {@link UpdateValues}.
     */
    record CreationValues(String name, Instant progressStartedAt) {

        public CreationValues {
            progressStartedAt = toMicros(progressStartedAt);
        }
    }

    record Update(PushChange pushChange, UpdateValues parsedValues) implements ProgramChange {}

    /**
     * An update sends every field, as a create does. The database keeps {@code progressStartedAt} to the microsecond,
     * so a finer time is cut to it here. The recorded change, the stored row, and a pull then show the same time, and a
     * resent time compares equal to the stored one.
     */
    record UpdateValues(String name, Instant progressStartedAt) {

        public UpdateValues {
            progressStartedAt = toMicros(progressStartedAt);
        }

        static UpdateValues of(Program program) {
            return new UpdateValues(program.getName(), program.getProgressStartedAt());
        }
    }

    record Deletion(PushChange pushChange) implements ProgramChange {}

    private static Instant toMicros(Instant time) {
        return time == null ? null : time.truncatedTo(ChronoUnit.MICROS);
    }
}
