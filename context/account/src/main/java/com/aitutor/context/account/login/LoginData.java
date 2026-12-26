package com.aitutor.context.account.login;

import java.time.Instant;
import java.util.UUID;

public record LoginData(UUID loginSessionId, UUID accountId, Instant absoluteExpiresAt, boolean revoked,
    long authVersion) { }
