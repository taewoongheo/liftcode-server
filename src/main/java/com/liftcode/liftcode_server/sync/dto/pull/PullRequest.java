package com.liftcode.liftcode_server.sync.dto.pull;

import java.util.UUID;

public record PullRequest (
        UUID deviceId,
        Long afterSequence) {}
