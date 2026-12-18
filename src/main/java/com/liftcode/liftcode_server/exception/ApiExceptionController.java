package com.liftcode.liftcode_server.exception;

import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import java.time.Instant;

/**
 * Returns 400 for an invalid client request, 401 for an invalid sign-in or refresh credential or a deleted user,
 * 429 for a user over the rate limit, 503 when an outside service fails, and 500 for any other exception. A request without a valid access token is rejected with 401 by Spring Security before it
 * reaches a controller, so this class does not write that response.
 * Extends {@link ResponseEntityExceptionHandler} so that Spring MVC exceptions, such as an unreadable body
 * or an unknown path, keep their own status codes. Without it, the {@link Exception} handler would turn
 * them into 500.
 */
@Slf4j
@RestControllerAdvice
public class ApiExceptionController extends ResponseEntityExceptionHandler {

    private static final String INTERNAL_ERROR_MESSAGE = "Internal server error";
    private static final String UNAVAILABLE_MESSAGE = "Temporarily unavailable. Try again later.";
    private static final String TOO_MANY_REQUESTS_MESSAGE = "Too many requests. Try again later.";

    @ExceptionHandler(InvalidRequestException.class)
    public ResponseEntity<ErrorResult> invalidRequestExceptionHandler(InvalidRequestException e) {
        log.info("Invalid request: {}", e.getMessage(), e.getCause());
        return errorResult(HttpStatus.BAD_REQUEST, ErrorCode.INVALID_REQUEST, e.getMessage());
    }

    @ExceptionHandler(UnauthenticatedException.class)
    public ResponseEntity<ErrorResult> unauthenticatedExceptionHandler(UnauthenticatedException e) {
        log.info("Unauthenticated: {}", e.getMessage(), e.getCause());
        return errorResult(HttpStatus.UNAUTHORIZED, ErrorCode.UNAUTHENTICATED, e.getMessage());
    }

    /**
     * Not logged: a client that keeps sending would fill the log with one line per refused request.
     */
    @ExceptionHandler(TooManyRequestsException.class)
    public ResponseEntity<ErrorResult> tooManyRequestsExceptionHandler(TooManyRequestsException e) {
        long seconds = Math.max(1, (e.getRetryAfter().toMillis() + 999) / 1000);
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header(HttpHeaders.RETRY_AFTER, Long.toString(seconds))
                .body(new ErrorResult(ErrorCode.TOO_MANY_REQUESTS, TOO_MANY_REQUESTS_MESSAGE, Instant.now()));
    }

    @ExceptionHandler(ServiceUnavailableException.class)
    public ResponseEntity<ErrorResult> serviceUnavailableExceptionHandler(ServiceUnavailableException e) {
        log.error("Service unavailable", e);
        return errorResult(HttpStatus.SERVICE_UNAVAILABLE, ErrorCode.SERVICE_UNAVAILABLE, UNAVAILABLE_MESSAGE);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResult> exceptionHandler(Exception e) {
        log.error("Unhandled exception", e);
        return errorResult(HttpStatus.INTERNAL_SERVER_ERROR, ErrorCode.INTERNAL_ERROR, INTERNAL_ERROR_MESSAGE);
    }

    /**
     * Writes the response for a Spring MVC exception as an {@link ErrorResult} instead of a {@link ProblemDetail}.
     */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(
            Exception e, Object body, HttpHeaders headers, HttpStatusCode statusCode, WebRequest request) {
        ResponseEntity<Object> problemResponse = super.handleExceptionInternal(e, body, headers, statusCode, request);
        if (problemResponse == null) {
            return null;
        }
        if (statusCode.is5xxServerError()) {
            log.error("Unhandled exception", e);
            return ResponseEntity.status(statusCode).headers(problemResponse.getHeaders())
                    .body(new ErrorResult(ErrorCode.INTERNAL_ERROR, INTERNAL_ERROR_MESSAGE, Instant.now()));
        }
        String message = problemResponse.getBody() instanceof ProblemDetail problemDetail
                ? problemDetail.getDetail()
                : null;
        return ResponseEntity.status(statusCode).headers(problemResponse.getHeaders())
                .body(new ErrorResult(ErrorCode.INVALID_REQUEST, message, Instant.now()));
    }

    private static ResponseEntity<ErrorResult> errorResult(HttpStatus status, ErrorCode code, String message) {
        return ResponseEntity.status(status).body(new ErrorResult(code, message, Instant.now()));
    }
}
