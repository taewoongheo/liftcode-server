package com.liftcode.liftcode_server.exception;

import lombok.Getter;

import java.time.Duration;

/**
 * Thrown when a user sends more requests than the rate limit allows. The response status is 429, with
 * {@code Retry-After} set to {@link #getRetryAfter()}, and the client retries after that time.
 */
@Getter
public class TooManyRequestsException extends RuntimeException {

    private final Duration retryAfter;

    public TooManyRequestsException(Duration retryAfter) {
        super("Too many requests");
        this.retryAfter = retryAfter;
    }
}
