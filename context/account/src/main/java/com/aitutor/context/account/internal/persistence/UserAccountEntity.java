package com.aitutor.context.account.internal.persistence;

import com.aitutor.shared.persistence.AuditedEntity;
import com.aitutor.context.account.AccountProfileResult;
import com.aitutor.context.account.AccountRole;
import com.aitutor.context.account.SchoolLevel;
import com.aitutor.context.account.login.CredentialsData;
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
@Table(name = "user_account")
public class UserAccountEntity extends AuditedEntity {
    @Id
    @Column(name = "id")
    private UUID accountId;

    @Column(name = "login_id", nullable = false, length = 32)
    private String loginId;

    @Column(nullable = false, length = 40)
    private String nickname;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private AccountRole role;

    @Column(name = "parent_account_id")
    private UUID parentAccountId;

    @Enumerated(EnumType.STRING)
    @Column(name = "school_level", length = 16)
    private SchoolLevel schoolLevel;

    private Integer grade;

    @Column(name = "password_hash", nullable = false)
    private String passwordHash;

    @Column(name = "auth_version", nullable = false)
    private long authVersion;

    protected UserAccountEntity() { }

    public UserAccountEntity(AccountProfileResult profile, UUID parentAccountId, String passwordHash, String actor) {
        super(actor);
        this.accountId = profile.accountId();
        this.loginId = profile.loginId();
        this.nickname = profile.nickname();
        this.role = profile.role();
        this.parentAccountId = parentAccountId;
        this.schoolLevel = profile.schoolLevel();
        this.grade = profile.grade();
        this.passwordHash = passwordHash;
    }

    public UUID accountId() {
        return accountId;
    }

    public CredentialsData toCredentialsData() {
        return new CredentialsData(accountId, passwordHash, authVersion, role);
    }

    public AccountProfileResult toProfile() {
        return new AccountProfileResult(accountId, loginId, nickname, role, schoolLevel, grade);
    }

    public void updateStudent(AccountProfileResult profile, UUID parentId, Instant now) {
        nickname = profile.nickname();
        schoolLevel = profile.schoolLevel();
        grade = profile.grade();
        recordUpdate(parentId.toString(), now);
    }

    public void changePassword(String newPasswordHash, String actor, Instant now) {
        passwordHash = newPasswordHash;
        authVersion++;
        recordUpdate(actor, now);
    }
}
