package com.aitutor.context.account;

import com.aitutor.context.account.login.CredentialsData;
import com.aitutor.context.account.login.LoginData;
import com.aitutor.context.account.login.RefreshStateData;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AccountRepository {
    void insertAccount(AccountProfileResult profile, UUID parentId, String passwordHash, String actor);

    boolean isParent(UUID accountId);

    List<AccountProfileResult> findStudents(UUID parentId);

    Optional<AccountProfileResult> lockStudent(UUID parentId, UUID studentId);

    void updateStudent(AccountProfileResult profile, UUID parentId, Instant now);

    Optional<AccountProfileResult> findActiveProfile(UUID accountId, long authVersion);

    Optional<CredentialsData> lockCredentials(String loginId);

    Optional<CredentialsData> lockCredentials(UUID accountId);

    void insertLoginSession(LoginData loginData, AuthRealm realm);

    RefreshStateData findRefreshTokenState(String refreshTokenHash);

    void useRefreshToken(String refreshTokenHash, UUID accountId, Instant now);

    Optional<LoginData> lockLoginSession(String refreshTokenHash, AuthRealm realm);

    void revokeLoginSession(LoginData loginData, Instant now);

    void insertRefreshToken(String refreshTokenHash, LoginData loginData, Instant refreshTokenExpiresAt);

    void changePassword(UUID accountId, String passwordHash, String actor, Instant now);

    void revokeAccountLogins(UUID accountId, String actor, Instant now);

    boolean isLoginActive(UUID loginSessionId, UUID accountId, AuthRealm realm, Instant now);
}
