package com.aitutor.context.account.internal.persistence;

import com.aitutor.shared.persistence.AuditedEntity;
import com.aitutor.context.account.AuthRealm;
import com.aitutor.context.account.login.LoginData;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.ExcludeSuperclassListeners;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@ExcludeSuperclassListeners
@Table(name = "auth_login_session")
public class AuthLoginSessionEntity extends AuditedEntity {
    @Id
    @Column(name = "id")
    private UUID loginSessionId;

    @Column(name = "user_id", nullable = false)
    private UUID accountId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private AuthRealm realm;

    @Column(name = "absolute_expires_at", nullable = false)
    private Instant absoluteExpiresAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    @Column(name = "auth_version", nullable = false)
    private long authVersion;

    protected AuthLoginSessionEntity() { }

    public static AuthLoginSessionEntity fromData(LoginData loginData, AuthRealm realm) {
        return new AuthLoginSessionEntity(loginData, realm);
    }

    private AuthLoginSessionEntity(LoginData loginData, AuthRealm realm) {
        super(loginData.accountId().toString());
        this.realm = realm;
        loginSessionId = loginData.loginSessionId();
        accountId = loginData.accountId();
        absoluteExpiresAt = loginData.absoluteExpiresAt();
        authVersion = loginData.authVersion();
    }

    public LoginData toData() {
        return new LoginData(loginSessionId, accountId, absoluteExpiresAt, revokedAt != null, authVersion);
    }

    public void revoke(Instant revokedAt) {
        this.revokedAt = revokedAt;
        recordUpdate(accountId.toString(), revokedAt);
    }
}
