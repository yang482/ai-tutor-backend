package com.aitutor.context.account.login;

import com.aitutor.context.account.AccountRole;

import java.util.UUID;

public record CredentialsData(UUID accountId, String passwordHash, long authVersion, AccountRole role) { }
