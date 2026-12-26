package com.aitutor.context.account;

import java.time.Instant;
import java.util.UUID;

/**
 * 서명 검증을 마친 액세스 토큰의 내용.
 *
 * @param authVersion    계정의 인증 버전. 토큰에 없거나 숫자가 아니면 비어 있다.
 * @param loginSessionId 발급한 로그인 세션. 토큰에 없거나 UUID 형식이 아니면 비어 있다.
 */
public record AccessTokenClaims(UUID accountId, Long authVersion, UUID loginSessionId, Instant expiresAt) { }
