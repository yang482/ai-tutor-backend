package com.aitutor.context.account.login;

import java.time.Instant;

public record AuthTokensResult(String accessToken, Instant accessExpiresAt, String refreshToken,
    Instant refreshExpiresAt) { }
