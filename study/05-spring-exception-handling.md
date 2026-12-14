# How Spring turns exceptions into error responses

**Status.** To study. The code below is `ApiExceptionController` as of commit `cb06dc3`.

```java
@Slf4j
@RestControllerAdvice
public class ApiExceptionController extends ResponseEntityExceptionHandler {

    private static final String INTERNAL_ERROR_MESSAGE = "Internal server error";

    @ExceptionHandler(InvalidRequestException.class)
    public ResponseEntity<ErrorResult> invalidRequestExceptionHandler(InvalidRequestException e) {
        log.info("Invalid request: {}", e.getMessage(), e.getCause());
        return errorResult(HttpStatus.BAD_REQUEST, ErrorCode.INVALID_REQUEST, e.getMessage());
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResult> exceptionHandler(Exception e) {
        log.error("Unhandled exception", e);
        return errorResult(HttpStatus.INTERNAL_SERVER_ERROR, ErrorCode.INTERNAL_ERROR, INTERNAL_ERROR_MESSAGE);
    }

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
```

## Goal

Every error response uses `ErrorResult` (`code`, `message`, `timestamp`).

| Exception | Status | `code` |
|---|---|---|
| `InvalidRequestException`, thrown where a request is validated | 400 | `INVALID_REQUEST` |
| A Spring MVC request error, such as an unreadable body, an unknown path, or an unsupported method | Spring's own status (400, 404, 405, ...) | `INVALID_REQUEST` |
| Any other exception | 500 | `INTERNAL_ERROR` |

## Where an exception is handled

```
WAS <- filter <- DispatcherServlet <- interceptor <- controller (throws)
                       |
                       +-- catches the exception, finds an @ExceptionHandler, and writes a normal response
```

`DispatcherServlet` wraps both the handler lookup and the controller call. A 405 is thrown during the lookup, before any controller runs, and reaches the same handlers. The filter and the WAS see an ordinary 4xx or 5xx response. Only an exception without a matching handler reaches the WAS, which forwards it to `/error` and Spring Boot's default body (`timestamp`, `status`, `error`, `path`).

## Choosing a handler

When several `@ExceptionHandler` methods match, Spring picks the one whose type is closest to the thrown exception. `@ExceptionHandler(Exception.class)` matches everything but always loses to a more specific handler.

## Why the advice extends `ResponseEntityExceptionHandler`

Without a custom advice, Spring's `DefaultHandlerExceptionResolver` already returns the correct status for its own exceptions. An `@ExceptionHandler(Exception.class)` runs before that resolver and turns those exceptions into 500.

`ResponseEntityExceptionHandler` declares one handler for about 20 Spring MVC exceptions (20 in Spring 7.1). Extending it puts that handler in our advice. It is closer to those exceptions than our `Exception` handler, so they keep their own status.

## Two kinds of Spring exceptions

| Kind | Examples | Response body |
|---|---|---|
| Implements `ErrorResponse`; a `ServletException` that only occurs while handling a request | 405 `HttpRequestMethodNotSupportedException`, 404 `NoResourceFoundException`, 415 `HttpMediaTypeNotSupportedException` | Built in the exception's constructor and read with `getBody()` |
| A general exception that can also occur outside request handling | 400 `HttpMessageNotReadableException`, 400 `TypeMismatchException` | Built by `ResponseEntityExceptionHandler` with a fixed message, such as `Failed to read request` |

`HttpMessageNotReadableException` can also occur when the server reads another server's response, where it is not the client's fault. The exception cannot carry a 400 response, so the handler decides when it knows the exception came from an incoming request.

The exception message (`getMessage()`) is never sent. It can contain internal class names.

## The `handleExceptionInternal` override

Every handler in `ResponseEntityExceptionHandler` ends in `handleExceptionInternal(e, body, headers, statusCode, request)`. The override:

1. Calls `super.handleExceptionInternal(...)`. For an `ErrorResponse`, the handler passes a null `body`, and the parent fills it from the exception.
2. Reads `detail` from the resulting `ProblemDetail` and returns an `ErrorResult` with the same status and headers.

The first version (commit `d2d3435`) skipped step 1 and read only the `body` argument, so the message for a 405 was null:

```java
// First version: body is null for a 405, so message is null.
String message = body instanceof ProblemDetail problemDetail ? problemDetail.getDetail() : null;
```

## Questions to study

- In what order do the `HandlerExceptionResolver`s run, and what does each one do?
- How does `@ExceptionHandler` match an exception's cause? A corrupted change log once returned 400 because an `IllegalArgumentException` was the cause of a data access exception.
- How do `ErrorResponse.updateAndGetBody` and a `MessageSource` customize the messages?
- Is it worth replacing `ErrorResult` with `ProblemDetail`? `ProblemDetail` would remove the override.
