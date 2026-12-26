package com.aitutor.shared.web.auth;

import com.aitutor.context.account.AccountProfileResult;
import com.aitutor.context.account.AccountService;
import com.aitutor.context.account.AuthRealm;
import com.aitutor.context.account.login.AuthTokensResult;
import com.aitutor.shared.web.auth.request.ChangePasswordRequest;
import com.aitutor.shared.web.auth.request.LoginRequest;
import com.aitutor.shared.web.auth.request.RefreshTokenRequest;
import com.aitutor.shared.web.auth.response.CsrfResponse;
import com.aitutor.shared.web.auth.response.ProfileResponse;
import com.aitutor.shared.web.auth.response.TokenResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseCookie;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.WebUtils;

import java.security.Principal;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

@RestController
@RequestMapping("/api/auth")
public class AuthController {
    public static final String WEB_HEADER = "X-AI-Tutor-Web";

    private final AccountService accounts;
    private final String refreshCookie;

    AuthController(AccountService accounts, AuthRealm realm) {
        this.accounts = accounts;
        this.refreshCookie = refreshCookieName(realm);
    }

    static String refreshCookieName(AuthRealm realm) {
        return realm == AuthRealm.ADMIN ? "aitutor_admin_refresh" : "aitutor_refresh";
    }

    @GetMapping("/csrf")
    CsrfResponse csrf(CsrfToken csrf) {
        return new CsrfResponse(csrf.getHeaderName(), csrf.getToken());
    }

    @PostMapping(value = "/password/change", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void changePassword(Principal principal, @RequestBody ChangePasswordRequest changePasswordRequest,
                        HttpServletRequest request, HttpServletResponse response) {
        if (!accounts.changePassword(UUID.fromString(principal.getName()), changePasswordRequest.currentPassword(),
            changePasswordRequest.newPassword())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "현재 비밀번호를 확인해 주세요.");
        }
        if (isWeb(request)) {
            setCookie("", Duration.ZERO, request, response);
        }
    }

    @PostMapping(value = "/login", consumes = MediaType.APPLICATION_JSON_VALUE)
    TokenResponse login(@RequestBody LoginRequest loginRequest, HttpServletRequest request,
        HttpServletResponse response) {
        var authTokensResult = accounts.login(loginRequest.loginId(), loginRequest.password(), request.getRemoteAddr())
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "로그인 ID 또는 비밀번호를 확인해 주세요."));
        return respond(authTokensResult, isWeb(request), request, response);
    }

    @PostMapping("/refresh")
    TokenResponse refresh(@RequestBody(required = false) RefreshTokenRequest refreshTokenRequest,
                          HttpServletRequest request, HttpServletResponse response) {
        String refreshToken = refreshCredential(refreshTokenRequest, request);
        var authTokensResult = accounts.refresh(refreshToken)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "다시 로그인해 주세요."));
        return respond(authTokensResult, isWeb(request), request, response);
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void logout(@RequestBody(required = false) RefreshTokenRequest refreshTokenRequest,
                HttpServletRequest request, HttpServletResponse response) {
        accounts.logout(refreshCredential(refreshTokenRequest, request));
        if (isWeb(request)) {
            setCookie("", Duration.ZERO, request, response);
        }
    }

    @GetMapping("/me")
    ProfileResponse me(@AuthenticationPrincipal AccountProfileResult profile) {
        return ProfileResponse.from(profile);
    }

    private String refreshCredential(RefreshTokenRequest refreshTokenRequest, HttpServletRequest request) {
        var cookie = WebUtils.getCookie(request, refreshCookie);
        if (isWeb(request)) {
            return cookie == null ? null : cookie.getValue();
        }
        if (cookie != null) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "브라우저 요청 헤더를 확인해 주세요.");
        }
        return refreshTokenRequest == null ? null : refreshTokenRequest.refreshToken();
    }

    private TokenResponse respond(AuthTokensResult authTokensResult, boolean web, HttpServletRequest request,
                                  HttpServletResponse response) {
        if (web) {
            setCookie(authTokensResult.refreshToken(),
                Duration.between(Instant.now(), authTokensResult.refreshExpiresAt()), request, response);
        }
        return new TokenResponse(authTokensResult.accessToken(), authTokensResult.accessExpiresAt(),
            web ? null : authTokensResult.refreshToken());
    }

    private void setCookie(String value, Duration maxAge, HttpServletRequest request, HttpServletResponse response) {
        response.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from(refreshCookie, value)
            .httpOnly(true)
            .secure(true)
            .sameSite("Lax")
            .path(request.getContextPath() + "/api/auth")
            .maxAge(maxAge.isNegative() ? Duration.ZERO : maxAge)
            .build()
            .toString());
    }

    private static boolean isWeb(HttpServletRequest request) {
        return "1".equals(request.getHeader(WEB_HEADER));
    }
}
