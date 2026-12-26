package com.aitutor.context.account.login;

import java.time.Instant;

public record RefreshStateData(Instant expiresAt, boolean used) { }
