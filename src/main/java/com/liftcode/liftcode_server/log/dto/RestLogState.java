package com.liftcode.liftcode_server.log.dto;

import com.liftcode.liftcode_server.log.domain.RestLog;

import java.time.Instant;
import java.util.UUID;

/** A rest log as a create sends it and as pull returns it: a log never changes, so the two are the same. */
public record RestLogState(
        Instant completedAt,
        UUID programId,
        UUID programItemId,
        String programNameSnapshot,
        Integer itemPositionSnapshot) {

    public static RestLogState of(RestLog log) {
        return new RestLogState(log.getCompletedAt(), log.getProgramId(), log.getProgramItemId(),
                log.getProgramNameSnapshot(), log.getItemPositionSnapshot());
    }
}
