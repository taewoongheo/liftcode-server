package com.liftcode.liftcode_server.exception;

/**
 * Thrown when a sign-in or refresh credential is invalid. The response status is 401.
 */
public class UnauthenticatedException extends RuntimeException {

    public UnauthenticatedException(String message) {
        super(message);
    }

    public UnauthenticatedException(String message, Throwable cause) {
        super(message, cause);
    }
}
