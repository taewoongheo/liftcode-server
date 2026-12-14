package com.liftcode.liftcode_server.sync.dto.pull;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record PullOperation (
        Long sequence,
        UUID operationId,
        UUID deviceId,
        Instant occurredAt,
        List<PullChange> changes) {}
