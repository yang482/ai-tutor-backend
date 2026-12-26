package com.aitutor.app.admin.config;

import com.aitutor.context.account.AccessTokens;
import com.aitutor.context.account.AccountRole;
import com.aitutor.context.account.AuthRealm;
import com.aitutor.shared.web.auth.AuthWebConfiguration;
import com.aitutor.shared.web.auth.JwtAccessTokens;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;

@Configuration(proxyBeanMethods = false)
class AdminSecurityConfiguration {
    @Bean
    AuthRealm authRealm() {
        return AuthRealm.ADMIN;
    }

    @Bean
    JwtAccessTokens jwtAccessTokens(AuthRealm realm, @Value("${aitutor.admin.auth.jwt-key}") String jwtKey) {
        return new JwtAccessTokens(realm, jwtKey, "AITUTOR_ADMIN_AUTH_JWT_KEY");
    }

    @Bean
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
    SecurityFilterChain securityFilterChain(HttpSecurity http, JwtAccessTokens jwtTokens, AccessTokens tokens,
                                            AuthRealm realm) throws Exception {
        AuthWebConfiguration.configureHttp(http, jwtTokens, tokens, realm, true);
        return http.authorizeHttpRequests(requests -> requests
            .requestMatchers("/error").permitAll()
            .requestMatchers(HttpMethod.GET, "/api/auth/csrf").permitAll()
            .requestMatchers(HttpMethod.POST, "/api/auth/login", "/api/auth/refresh", "/api/auth/logout").permitAll()
            .requestMatchers("/api/auth/me", "/api/auth/password/change", "/api/admin/**")
                .hasRole(AccountRole.ADMIN.name())
            .anyRequest().denyAll()).build();
    }
}
