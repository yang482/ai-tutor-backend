package com.aitutor.context.account.internal.persistence;

import com.aitutor.shared.persistence.AuditedEntity;
import com.aitutor.context.account.login.LoginData;
import com.aitutor.context.account.login.RefreshStateData;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.ExcludeSuperclassListeners;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@ExcludeSuperclassListeners
@Table(name = "auth_refresh_token")
public class AuthRefreshTokenEntity extends AuditedEntity {
    @Id
    @Column(name = "token_hash", length = 64)
    private String refreshTokenHash;

    @Column(name = "login_session_id", nullable = false)
    private UUID loginSessionId;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "used_at")
    private Instant usedAt;

    protected AuthRefreshTokenEntity() { }

    public static AuthRefreshTokenEntity fromData(String refreshTokenHash, LoginData loginData, Instant expiresAt) {
        return new AuthRefreshTokenEntity(refreshTokenHash, loginData, expiresAt);
    }

    private AuthRefreshTokenEntity(String refreshTokenHash, LoginData loginData, Instant expiresAt) {
        super(loginData.accountId().toString());
        this.refreshTokenHash = refreshTokenHash;
        loginSessionId = loginData.loginSessionId();
        this.expiresAt = expiresAt;
    }

    public RefreshStateData toData() {
        return new RefreshStateData(expiresAt, usedAt != null);
    }

    public void use(UUID accountId, Instant usedAt) {
        this.usedAt = usedAt;
        recordUpdate(accountId.toString(), usedAt);
    }
}
