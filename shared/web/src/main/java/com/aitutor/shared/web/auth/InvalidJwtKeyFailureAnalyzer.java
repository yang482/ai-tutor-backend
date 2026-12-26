package com.aitutor.shared.web.auth;

import org.springframework.boot.diagnostics.AbstractFailureAnalyzer;
import org.springframework.boot.diagnostics.FailureAnalysis;

/** 서명 키 때문에 시작하지 못하면 스택 트레이스 대신 고치는 방법을 보여 준다. */
class InvalidJwtKeyFailureAnalyzer extends AbstractFailureAnalyzer<InvalidJwtKeyException> {
    @Override
    protected FailureAnalysis analyze(Throwable rootFailure, InvalidJwtKeyException cause) {
        return new FailureAnalysis(cause.getMessage(),
            "`openssl rand -base64 32`로 만든 값을 프로젝트 루트의 .env에 " + cause.variable()
                + "로 지정하세요. 학습 서버와 관리자 서버에는 서로 다른 값을 씁니다.", cause);
    }
}
