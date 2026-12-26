package com.aitutor.context.account.internal.persistence;

import com.aitutor.context.account.AccountProfileResult;
import com.aitutor.context.account.AccountRepository;
import com.aitutor.context.account.AccountRole;
import com.aitutor.context.account.AuthRealm;
import com.aitutor.context.account.login.CredentialsData;
import com.aitutor.context.account.login.LoginData;
import com.aitutor.context.account.login.RefreshStateData;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
class AccountJpaRepository implements AccountRepository {
    @PersistenceContext
    private EntityManager entities;

    @Override
    @Transactional
    public void insertAccount(AccountProfileResult profile, UUID parentId, String passwordHash, String actor) {
        try {
            entities.persist(new UserAccountEntity(profile, parentId, passwordHash, actor));
            entities.flush();
        } catch (ConstraintViolationException e) {
            if ("23505".equals(e.getSQLState())) {
                throw new DuplicateKeyException("Account already exists", e);
            }
            throw e;
        }
    }

    @Override
    public boolean isParent(UUID accountId) {
        return entities.createQuery(
            "select account.role from UserAccountEntity account where account.accountId = :accountId",
            AccountRole.class)
            .setParameter("accountId", accountId)
            .getSingleResultOrNull() == AccountRole.PARENT;
    }

    @Override
    public List<AccountProfileResult> findStudents(UUID parentId) {
        return entities.createQuery("""
            select new com.aitutor.context.account.AccountProfileResult(
                student.accountId, student.loginId, student.nickname, student.role, student.schoolLevel, student.grade)
            from UserAccountEntity student
            where student.parentAccountId = :parentId and student.role = :role
            order by student.loginId
            """, AccountProfileResult.class)
            .setParameter("parentId", parentId)
            .setParameter("role", AccountRole.STUDENT)
            .getResultList();
    }

    @Override
    public Optional<AccountProfileResult> lockStudent(UUID parentId, UUID studentId) {
        return Optional.ofNullable(entities.createQuery("""
            select student from UserAccountEntity student
            where student.accountId = :studentId and student.parentAccountId = :parentId and student.role = :role
            """, UserAccountEntity.class)
            .setParameter("studentId", studentId)
            .setParameter("parentId", parentId)
            .setParameter("role", AccountRole.STUDENT)
            .setLockMode(LockModeType.PESSIMISTIC_WRITE)
            .getSingleResultOrNull())
            .map(UserAccountEntity::toProfile);
    }

    @Override
    public void updateStudent(AccountProfileResult profile, UUID parentId, Instant now) {
        entities.find(UserAccountEntity.class, profile.accountId()).updateStudent(profile, parentId, now);
    }

    @Override
    public Optional<AccountProfileResult> findActiveProfile(UUID accountId, long authVersion) {
        return Optional.ofNullable(entities.createQuery("""
            select new com.aitutor.context.account.AccountProfileResult(
                account.accountId, account.loginId, account.nickname, account.role, account.schoolLevel, account.grade)
            from UserAccountEntity account
            where account.accountId = :accountId and account.authVersion = :version
            """, AccountProfileResult.class)
            .setParameter("accountId", accountId)
            .setParameter("version", authVersion)
            .getSingleResultOrNull());
    }

    @Override
    public Optional<CredentialsData> lockCredentials(String loginId) {
        var userAccountEntity = entities.createQuery("""
            select userAccount from UserAccountEntity userAccount where userAccount.loginId = :loginId
            """, UserAccountEntity.class)
            .setParameter("loginId", loginId)
            .setLockMode(LockModeType.PESSIMISTIC_WRITE)
            .getSingleResultOrNull();
        return Optional.ofNullable(userAccountEntity).map(UserAccountEntity::toCredentialsData);
    }

    @Override
    public Optional<CredentialsData> lockCredentials(UUID accountId) {
        return Optional.ofNullable(entities.find(UserAccountEntity.class, accountId, LockModeType.PESSIMISTIC_WRITE))
            .map(UserAccountEntity::toCredentialsData);
    }

    @Override
    public void insertLoginSession(LoginData loginData, AuthRealm realm) {
        entities.persist(AuthLoginSessionEntity.fromData(loginData, realm));
    }

    @Override
    public RefreshStateData findRefreshTokenState(String refreshTokenHash) {
        return entities.createQuery("""
            select refreshToken from AuthRefreshTokenEntity refreshToken where refreshToken.refreshTokenHash = :refreshTokenHash
            """, AuthRefreshTokenEntity.class)
            .setParameter("refreshTokenHash", refreshTokenHash)
            .getSingleResult()
            .toData();
    }

    @Override
    public void useRefreshToken(String refreshTokenHash, UUID accountId, Instant now) {
        entities.find(AuthRefreshTokenEntity.class, refreshTokenHash).use(accountId, now);
    }

    @Override
    public Optional<LoginData> lockLoginSession(String refreshTokenHash, AuthRealm realm) {
        var authLoginSessionEntity = entities.createQuery("""
            select loginSession from AuthLoginSessionEntity loginSession
            where loginSession.realm = :realm and loginSession.loginSessionId = (
                select refreshToken.loginSessionId from AuthRefreshTokenEntity refreshToken
                where refreshToken.refreshTokenHash = :refreshTokenHash
            )
            """, AuthLoginSessionEntity.class)
            .setParameter("refreshTokenHash", refreshTokenHash)
            .setParameter("realm", realm)
            .setLockMode(LockModeType.PESSIMISTIC_WRITE)
            .getSingleResultOrNull();
        return Optional.ofNullable(authLoginSessionEntity).map(AuthLoginSessionEntity::toData);
    }

    @Override
    public void revokeLoginSession(LoginData loginData, Instant now) {
        entities.find(AuthLoginSessionEntity.class, loginData.loginSessionId()).revoke(now);
    }

    @Override
    public void insertRefreshToken(String refreshTokenHash, LoginData loginData, Instant refreshTokenExpiresAt) {
        entities.persist(AuthRefreshTokenEntity.fromData(refreshTokenHash, loginData, refreshTokenExpiresAt));
    }

    @Override
    public void changePassword(UUID accountId, String passwordHash, String actor, Instant now) {
        entities.find(UserAccountEntity.class, accountId).changePassword(passwordHash, actor, now);
    }

    @Override
    public void revokeAccountLogins(UUID accountId, String actor, Instant now) {
        entities.createQuery("""
            update AuthLoginSessionEntity loginSession
            set loginSession.revokedAt = :now, loginSession.updatedAt = :now, loginSession.updatedBy = :actor
            where loginSession.accountId = :accountId and loginSession.revokedAt is null
            """)
            .setParameter("now", now)
            .setParameter("actor", actor)
            .setParameter("accountId", accountId)
            .executeUpdate();
    }

    @Override
    public boolean isLoginActive(UUID loginSessionId, UUID accountId, AuthRealm realm, Instant now) {
        return entities.createQuery("""
            select login.loginSessionId from AuthLoginSessionEntity login
            where login.loginSessionId = :loginSessionId and login.accountId = :accountId
              and login.realm = :realm and login.revokedAt is null and login.absoluteExpiresAt > :now
            """, UUID.class)
            .setParameter("loginSessionId", loginSessionId)
            .setParameter("accountId", accountId)
            .setParameter("realm", realm)
            .setParameter("now", now)
            .getSingleResultOrNull() != null;
    }
}
