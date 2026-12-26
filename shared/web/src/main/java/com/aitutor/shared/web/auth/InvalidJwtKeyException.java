package com.aitutor.shared.web.auth;

/** JWT 서명 키가 없거나 형식이 맞지 않는다. 키 값은 메시지에 담지 않는다. */
public class InvalidJwtKeyException extends RuntimeException {
    private final String variable;

    InvalidJwtKeyException(String variable) {
        super(variable + "에는 32바이트를 Base64로 인코딩한 값이 필요합니다.");
        this.variable = variable;
    }

    String variable() {
        return variable;
    }
}
