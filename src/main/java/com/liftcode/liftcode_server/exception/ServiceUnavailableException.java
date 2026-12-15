package com.liftcode.liftcode_server.exception;

/**
 * Thrown when a request cannot be served now because an outside service fails or is not configured. The response
 * status is 503, and the client can retry. The message goes to the log, not to the client.
 */
public class ServiceUnavailableException extends RuntimeException {

    public ServiceUnavailableException(String message) {
        super(message);
    }

    public ServiceUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
