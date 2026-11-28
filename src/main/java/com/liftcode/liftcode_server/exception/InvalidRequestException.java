package com.liftcode.liftcode_server.exception;

/**
 * 클라이언트가 보낸 요청이 잘못되었을 때 던진다. 400 으로 응답한다.
 * 값이 클라이언트에게서 왔다는 것을 아는 요청 검증 지점에서만 던지고, 서버 내부 오류에는 쓰지 않는다.
 */
public class InvalidRequestException extends RuntimeException {

    public InvalidRequestException(String message) {
        super(message);
    }

    public InvalidRequestException(String message, Throwable cause) {
        super(message, cause);
    }
}
