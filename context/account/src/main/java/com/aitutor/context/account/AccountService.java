package com.aitutor.context.account;

import com.aitutor.context.account.login.AuthTokensResult;
import com.aitutor.context.account.login.CredentialsData;
import com.aitutor.context.account.login.LoginData;
import com.aitutor.context.account.registration.RegistrationCommand;
import com.aitutor.context.account.student.CreateStudentCommand;
import com.aitutor.context.account.student.UpdateStudentCommand;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
public class AccountService {
    private static final Pattern LOGIN_ID = Pattern.compile("[a-z0-9_-]{1,32}");
    private static final Duration INACTIVITY = Duration.ofDays(14);
    private static final Duration SESSION_LIFETIME = Duration.ofDays(30);

    private final AccountRepository repository;
    private final AccountSecrets secrets;
    private final PasswordEncoder passwords;
    private final AccessTokens accessTokens;
    private final AuthRealm realm;
    private final String dummyPassword;
    private final LoginRateLimit rateLimit = new LoginRateLimit();

    AccountService(
        AccountRepository repository, AccountSecrets secrets, PasswordEncoder passwords,
        AccessTokens accessTokens, AuthRealm realm) {
        this.repository = repository;
        this.secrets = secrets;
        this.passwords = passwords;
        this.accessTokens = accessTokens;
        this.realm = realm;
        this.dummyPassword = passwords.encode(secrets.newToken());
    }

    @Transactional
    public AccountProfileResult register(RegistrationCommand registrationCommand, String remoteAddress) {
        if (!rateLimit.allow("register:" + remoteAddress, 15)) {
            throw new AccountException(AccountException.Reason.RATE_LIMITED);
        }
        return createAccount(
            registrationCommand.loginId(), registrationCommand.nickname(), registrationCommand.password(),
            AccountRole.PARENT, null, null, null);
    }

    @Transactional
    public AccountProfileResult createAdmin(String loginId, String nickname, String password) {
        return createAccount(loginId, nickname, password, AccountRole.ADMIN, null, null, null);
    }

    @Transactional(readOnly = true)
    public List<AccountProfileResult> students(UUID parentId) {
        requireParent(parentId);
        return repository.findStudents(parentId);
    }

    /** 부모에게 연결된 학생을 잠그지 않고 읽는다. */
    @Transactional(readOnly = true)
    public AccountProfileResult student(UUID parentId, UUID studentId) {
        requireParent(parentId);
        return repository.findStudents(parentId).stream()
            .filter(student -> student.accountId().equals(studentId))
            .findFirst()
            .orElseThrow(AccountService::studentNotFound);
    }

    /** 부모에게 연결된 학생 행을 잠근다. 잠금은 호출자의 트랜잭션이 끝날 때까지 유지된다. */
    @Transactional(propagation = Propagation.MANDATORY)
    public AccountProfileResult lockStudent(UUID parentId, UUID studentId) {
        return requireStudent(parentId, studentId);
    }

    @Transactional
    public AccountProfileResult createStudent(UUID parentId, CreateStudentCommand command) {
        requireParent(parentId);
        validateGrade(command.schoolLevel(), command.grade());
        return createAccount(command.loginId(), command.nickname(), command.password(), AccountRole.STUDENT,
            parentId, command.schoolLevel(), command.grade());
    }

    @Transactional
    public AccountProfileResult updateStudent(UUID parentId, UUID studentId, UpdateStudentCommand command) {
        var student = requireStudent(parentId, studentId);
        String nickname = command.nickname() == null ? student.nickname() : validatedNickname(command.nickname());
        SchoolLevel schoolLevel = command.schoolLevel() == null ? student.schoolLevel() : command.schoolLevel();
        Integer grade = command.grade() == null ? student.grade() : command.grade();
        validateGrade(schoolLevel, grade);
        var updated = new AccountProfileResult(studentId, student.loginId(), nickname, student.role(),
            schoolLevel, grade);
        if (!updated.equals(student)) {
            repository.updateStudent(updated, parentId, Instant.now());
        }
        return updated;
    }

    @Transactional
    public void resetStudentPassword(UUID parentId, UUID studentId, String password) {
        requireStudent(parentId, studentId);
        requireValidPassword(password);
        updatePassword(studentId, password, parentId.toString());
    }

    private AccountProfileResult createAccount(
        String loginIdInput, String nickname, String password, AccountRole role, UUID parentId,
        SchoolLevel schoolLevel, Integer grade) {
        String loginId = normalizedLoginId(loginIdInput);
        if (loginId == null) {
            throw new AccountException(AccountException.Reason.INVALID_INPUT, "로그인 ID를 확인해 주세요.");
        }
        requireValidPassword(password);
        var profile = new AccountProfileResult(UUID.randomUUID(), loginId, validatedNickname(nickname), role,
            schoolLevel, grade);
        String actor = switch (role) {
            case ADMIN -> "system";
            case PARENT -> profile.getName();
            case STUDENT -> parentId.toString();
        };
        try {
            repository.insertAccount(profile, parentId, passwords.encode(password), actor);
        } catch (DuplicateKeyException e) {
            throw new AccountException(AccountException.Reason.DUPLICATE_ACCOUNT, "계정을 만들 수 없습니다.");
        }
        return profile;
    }

    private void requireParent(UUID parentId) {
        if (!repository.isParent(parentId)) {
            throw new AccountException(AccountException.Reason.FORBIDDEN);
        }
    }

    private AccountProfileResult requireStudent(UUID parentId, UUID studentId) {
        requireParent(parentId);
        return repository.lockStudent(parentId, studentId)
            .orElseThrow(AccountService::studentNotFound);
    }

    private static AccountException studentNotFound() {
        return new AccountException(AccountException.Reason.NOT_FOUND, "학생을 찾을 수 없습니다.");
    }

    private static String validatedNickname(String value) {
        String nickname = value == null ? "" : value.strip();
        if (nickname.isEmpty() || nickname.length() > 40) {
            throw new AccountException(AccountException.Reason.INVALID_INPUT, "닉네임을 1~40자로 입력해 주세요.");
        }
        return nickname;
    }

    private static void validateGrade(SchoolLevel schoolLevel, Integer grade) {
        if (schoolLevel == null || grade == null || grade < 1
            || grade > (schoolLevel == SchoolLevel.ELEMENTARY ? 6 : 3)) {
            throw new AccountException(AccountException.Reason.INVALID_INPUT, "학교급과 학년을 확인해 주세요.");
        }
    }

    @Transactional
    public Optional<AuthTokensResult> login(String loginIdInput, String password, String remoteAddress) {
        String loginId = normalizedLoginId(loginIdInput);
        if (!rateLimit.allow("login-ip:" + remoteAddress, 60) || !rateLimit.allow("login-id:" + loginId, 15)) {
            throw new AccountException(AccountException.Reason.RATE_LIMITED);
        }
        if (loginId == null || password == null || password.length() > 128) {
            return Optional.empty();
        }
        var optionalCredentialsData = repository.lockCredentials(loginId)
            .filter(credentials -> realm.allows(credentials.role()));
        if (!passwords.matches(password,
            optionalCredentialsData.map(CredentialsData::passwordHash).orElse(dummyPassword))
            || optionalCredentialsData.isEmpty()) {
            return Optional.empty();
        }
        var credentialsData = optionalCredentialsData.orElseThrow();
        UUID accountId = credentialsData.accountId();
        Instant now = Instant.now();
        var loginData = new LoginData(UUID.randomUUID(), accountId, now.plus(SESSION_LIFETIME), false,
            credentialsData.authVersion());
        repository.insertLoginSession(loginData, realm);
        return Optional.of(issue(loginData, now));
    }

    @Transactional
    public Optional<AuthTokensResult> refresh(String rawRefreshToken) {
        String refreshTokenHash = AccountSecrets.hashIfToken(rawRefreshToken);
        var optionalLoginData = lockLogin(refreshTokenHash);
        if (optionalLoginData.isEmpty()) {
            return Optional.empty();
        }
        var loginData = optionalLoginData.orElseThrow();
        Instant now = Instant.now();
        if (loginData.revoked() || !now.isBefore(loginData.absoluteExpiresAt())) {
            return Optional.empty();
        }
        if (!accessTokens.activeAccount(loginData.accountId(), loginData.authVersion())) {
            return Optional.empty();
        }
        var refreshStateData = repository.findRefreshTokenState(refreshTokenHash);
        if (refreshStateData.used()) {
            revoke(loginData, now);
            return Optional.empty();
        }
        if (!now.isBefore(refreshStateData.expiresAt())) {
            return Optional.empty();
        }
        repository.useRefreshToken(refreshTokenHash, loginData.accountId(), now);
        return Optional.of(issue(loginData, now));
    }

    @Transactional
    public void logout(String rawRefreshToken) {
        lockLogin(AccountSecrets.hashIfToken(rawRefreshToken)).filter(loginData -> !loginData.revoked())
            .ifPresent(loginData -> revoke(loginData, Instant.now()));
    }

    private Optional<LoginData> lockLogin(String refreshTokenHash) {
        if (refreshTokenHash == null) {
            return Optional.empty();
        }
        return repository.lockLoginSession(refreshTokenHash, realm);
    }

    private void revoke(LoginData loginData, Instant now) {
        repository.revokeLoginSession(loginData, now);
    }

    private AuthTokensResult issue(LoginData loginData, Instant now) {
        Instant accessExpiry = earlier(now.plus(Duration.ofMinutes(15)), loginData.absoluteExpiresAt());
        Instant refreshExpiry = earlier(now.plus(INACTIVITY), loginData.absoluteExpiresAt());
        String refreshToken = secrets.newToken();
        repository.insertRefreshToken(AccountSecrets.tokenHash(refreshToken), loginData, refreshExpiry);
        return new AuthTokensResult(accessTokens.issue(loginData, now, accessExpiry), accessExpiry, refreshToken,
            refreshExpiry);
    }

    @Transactional
    public boolean changePassword(UUID accountId, String currentPassword, String newPassword) {
        requireValidPassword(newPassword);
        if (currentPassword == null || currentPassword.length() > 128) {
            return false;
        }
        var optionalCredentialsData = repository.lockCredentials(accountId);
        if (optionalCredentialsData.isEmpty()
            || !passwords.matches(currentPassword, optionalCredentialsData.orElseThrow().passwordHash())) {
            return false;
        }
        updatePassword(accountId, newPassword, accountId.toString());
        return true;
    }

    @Transactional
    public boolean resetPassword(String loginIdInput, String newPassword) {
        requireValidPassword(newPassword);
        String loginId = normalizedLoginId(loginIdInput);
        if (loginId == null) {
            return false;
        }
        return repository.lockCredentials(loginId).filter(credentials -> credentials.role() != AccountRole.STUDENT)
            .map(credentialsData -> {
            updatePassword(credentialsData.accountId(), newPassword, "system");
            return true;
        }).orElse(false);
    }

    private void updatePassword(UUID accountId, String newPassword, String actor) {
        String passwordHash = passwords.encode(newPassword);
        Instant now = Instant.now();
        repository.changePassword(accountId, passwordHash, actor, now);
        repository.revokeAccountLogins(accountId, actor, now);
    }

    private static String normalizedLoginId(String value) {
        if (value == null) {
            return null;
        }
        String loginId = value.strip().toLowerCase(Locale.ROOT);
        return LOGIN_ID.matcher(loginId).matches() ? loginId : null;
    }

    private static void requireValidPassword(String password) {
        if (!validPassword(password)) {
            throw new AccountException(AccountException.Reason.INVALID_INPUT, "비밀번호는 8~128자로 입력해 주세요.");
        }
    }

    private static boolean validPassword(String password) {
        return password != null && password.length() >= 8 && password.length() <= 128;
    }

    private static Instant earlier(Instant first, Instant second) {
        return first.isBefore(second) ? first : second;
    }

}
