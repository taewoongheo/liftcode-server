package com.liftcode.liftcode_server.log.service;

import com.liftcode.liftcode_server.exception.InvalidRequestException;
import com.liftcode.liftcode_server.program.domain.Program;
import org.springframework.util.StringUtils;

/** Checks of the values that workout logs and rest logs have in common. */
final class LogValueChecks {

    private LogValueChecks() {}

    /** Checks the program name and the item position a log keeps, and returns the trimmed name. */
    static String checkProgramSnapshot(String programName, int itemPosition) {
        if (itemPosition < 0) {
            throw new InvalidRequestException("Field 'itemPositionSnapshot' must be 0 or more");
        }
        return trimName(programName, "programNameSnapshot", Program.MAX_NAME_LENGTH);
    }

    /**
     * Returns the name without surrounding spaces, and rejects one that is too short or too long. Matches the
     * database check, which trims only spaces and counts characters rather than UTF-16 code units.
     */
    static String trimName(String name, String field, int maxLength) {
        String trimmed = StringUtils.trimTrailingCharacter(StringUtils.trimLeadingCharacter(name, ' '), ' ');
        int length = trimmed.codePointCount(0, trimmed.length());
        if (length < 1 || length > maxLength) {
            throw new InvalidRequestException(
                    "Field '%s' must be 1 to %d characters long without surrounding spaces".formatted(field, maxLength));
        }
        return trimmed;
    }
}
