package com.aitutor.context.account;

import com.aitutor.context.account.login.LoginData;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * 액세스 토큰의 계정 쪽 검증. 서명 검증은 {@link AccessTokenPort}가 맡고, 여기서는 계정 인증 버전, 로그인 세션
 * 활성 여부, 이 서버가 허용하는 역할을 확인한다.
 */
@Component
public class AccessTokens {
    private final AccountRepository repository;
    private final AuthRealm realm;
    private final AccessTokenPort port;

    AccessTokens(AccountRepository repository, AuthRealm realm, AccessTokenPort port) {
        this.repository = repository;
        this.realm = realm;
        this.port = port;
    }

    /** HTTP 요청의 토큰. 계정 인증 버전과 역할을 확인한다. */
    public Optional<AccountProfileResult> activeProfile(AccessTokenClaims claims) {
        if (claims.authVersion() == null) {
            return Optional.empty();
        }
        return activeProfile(claims.accountId(), claims.authVersion());
    }

    /** 오래 유지되는 구독의 토큰. 만료와 로그인 세션 활성 여부도 매번 확인한다. */
    public Optional<AccountProfileResult> subscriptionProfile(AccessTokenClaims claims) {
        var now = Instant.now();
        if (!now.isBefore(claims.expiresAt()) || claims.loginSessionId() == null
            || !repository.isLoginActive(claims.loginSessionId(), claims.accountId(), realm, now)) {
            return Optional.empty();
        }
        return activeProfile(claims);
    }

    boolean activeAccount(UUID accountId, long authVersion) {
        return activeProfile(accountId, authVersion).isPresent();
    }

    String issue(LoginData loginData, Instant now, Instant expiresAt) {
        return port.issue(new AccessTokenClaims(loginData.accountId(), loginData.authVersion(),
            loginData.loginSessionId(), expiresAt), now);
    }

    private Optional<AccountProfileResult> activeProfile(UUID accountId, long authVersion) {
        return repository.findActiveProfile(accountId, authVersion).filter(profile -> realm.allows(profile.role()));
    }
}
