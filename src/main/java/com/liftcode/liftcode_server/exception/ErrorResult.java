package com.liftcode.liftcode_server.exception;
import org.springframework.http.HttpStatus;

import java.time.Instant;

public record ErrorResult(
        ErrorCode code,
        String message,
        Instant timestamp
) {}
