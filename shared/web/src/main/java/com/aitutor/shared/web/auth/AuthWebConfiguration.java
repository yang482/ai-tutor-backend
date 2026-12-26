package com.aitutor.shared.web.auth;

import com.aitutor.context.account.AccessTokens;
import com.aitutor.context.account.AccountRole;
import com.aitutor.context.account.AuthRealm;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.domain.AuditorAware;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.ObjectPostProcessor;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.annotation.web.configurers.RequestCacheConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.util.WebUtils;

import java.security.Principal;
import java.util.List;
import java.util.Optional;

@Configuration(proxyBeanMethods = false)
public class AuthWebConfiguration {
    @Bean
    PasswordEncoder passwordEncoder() {
        return Argon2PasswordEncoder.defaultsForSpringSecurity_v5_8();
    }

    @Bean
    AuditorAware<String> accountAuditor() {
        return () -> Optional.ofNullable(SecurityContextHolder.getContext().getAuthentication())
            .filter(auth -> auth.isAuthenticated() && !(auth instanceof AnonymousAuthenticationToken))
            .map(Principal::getName)
            .or(() -> Optional.of("system"));
    }

    public static void configureHttp(HttpSecurity http, JwtAccessTokens jwtTokens, AccessTokens tokens,
                                     AuthRealm realm, boolean csrfEnabled) {
        var csrfTokens = new CookieCsrfTokenRepository();
        if (realm == AuthRealm.ADMIN) {
            csrfTokens.setCookieName("AITUTOR_ADMIN_XSRF_TOKEN");
        }
        csrfTokens.setCookieCustomizer(cookie -> cookie.secure(true).sameSite("Lax"));
        RequestMatcher browserWrites = request -> csrfEnabled && CsrfFilter.DEFAULT_CSRF_MATCHER.matches(request)
            && ("1".equals(request.getHeader(AuthController.WEB_HEADER))
                || WebUtils.getCookie(request, AuthController.refreshCookieName(realm)) != null);
        http.headers(headers -> headers.cacheControl(Customizer.withDefaults()))
            .cors(Customizer.withDefaults())
            .csrf(csrf -> csrf
                .csrfTokenRepository(csrfTokens)
                .withObjectPostProcessor(new ObjectPostProcessor<CsrfFilter>() {
                    @Override
                    public <T extends CsrfFilter> T postProcess(T filter) {
                        // The resource server otherwise skips CSRF for every bearer request, including browser writes.
                        filter.setRequireCsrfProtectionMatcher(browserWrites);
                        return filter;
                    }
                }))
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .requestCache(RequestCacheConfigurer::disable)
            .logout(AbstractHttpConfigurer::disable)
            .oauth2ResourceServer(oauth -> oauth.jwt(jwt -> jwt
                .decoder(jwtTokens.decoder())
                .jwtAuthenticationConverter(token -> {
                    var profile = tokens.activeProfile(JwtAccessTokens.claims(token))
                        .orElseThrow(() -> new InvalidBearerTokenException("Account credentials are no longer valid"));
                    return UsernamePasswordAuthenticationToken.authenticated(
                        profile, null, List.of(authority(profile.role())));
                })));
    }

    public static SimpleGrantedAuthority authority(AccountRole role) {
        return new SimpleGrantedAuthority("ROLE_" + role.name());
    }
}
