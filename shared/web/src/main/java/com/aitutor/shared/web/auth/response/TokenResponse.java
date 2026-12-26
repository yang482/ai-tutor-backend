package com.aitutor.shared.web.auth.response;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Instant;

public record TokenResponse(String accessToken, Instant expiresAt,
                            @JsonInclude(JsonInclude.Include.NON_NULL) String refreshToken) { }
