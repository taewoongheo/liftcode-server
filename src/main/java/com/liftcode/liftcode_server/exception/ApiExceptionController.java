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
 * 클라이언트 요청 오류는 400, 그 밖의 예외는 500 으로 응답한다.
 * ResponseEntityExceptionHandler 를 상속해 깨진 JSON, 없는 경로 같은 Spring MVC 예외는 원래 상태 코드를 유지한다.
 * 상속하지 않으면 Exception 핸들러가 이 예외들까지 잡아 500 으로 바꾼다.
 */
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

    /**
     * Spring MVC 예외의 응답 본문을 ProblemDetail 대신 ErrorResult 로 맞춘다.
     */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(
            Exception e, Object body, HttpHeaders headers, HttpStatusCode statusCode, WebRequest request) {
        if (statusCode.is5xxServerError()) {
            log.error("Unhandled exception", e);
            return ResponseEntity.status(statusCode).headers(headers)
                    .body(new ErrorResult(ErrorCode.INTERNAL_ERROR, INTERNAL_ERROR_MESSAGE, Instant.now()));
        }
        // ProblemDetail 의 detail 은 "Failed to read request" 같은 일반 문구라 내부 정보를 드러내지 않는다.
        String message = body instanceof ProblemDetail problemDetail ? problemDetail.getDetail() : null;
        return ResponseEntity.status(statusCode).headers(headers)
                .body(new ErrorResult(ErrorCode.INVALID_REQUEST, message, Instant.now()));
    }

    private static ResponseEntity<ErrorResult> errorResult(HttpStatus status, ErrorCode code, String message) {
        return ResponseEntity.status(status).body(new ErrorResult(code, message, Instant.now()));
    }
}
