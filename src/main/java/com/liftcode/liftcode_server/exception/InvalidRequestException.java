package com.liftcode.liftcode_server.exception;

/**
 * Thrown when a client sends an invalid request. The response status is 400.
 * Throw it only where a request is validated and the value is known to come from the client.
 * Do not use it for server errors.
 */
public class InvalidRequestException extends RuntimeException {

    public InvalidRequestException(String message) {
        super(message);
    }

    public InvalidRequestException(String message, Throwable cause) {
        super(message, cause);
    }
}
