package com.liftcode.liftcode_server.exception;

import java.time.Instant;

public record ErrorResult(
        ErrorCode code,
        String message,
        Instant timestamp
) {}
