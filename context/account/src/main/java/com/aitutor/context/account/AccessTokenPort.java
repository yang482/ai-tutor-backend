package com.aitutor.context.account;

import java.time.Instant;
import java.util.Optional;

/** 액세스 토큰의 서명 형식. 서버 구분(발급처·대상)과 서명 키는 구현이 맡는다. */
public interface AccessTokenPort {
    String issue(AccessTokenClaims claims, Instant issuedAt);

    /** 서명, 발급처·대상, 만료, 주체 형식을 검증한다. 하나라도 맞지 않으면 비어 있다. */
    Optional<AccessTokenClaims> verify(String token);
}
