package com.aitutor.app.learning.config;

import com.aitutor.context.account.AccessTokens;
import com.aitutor.context.account.AuthRealm;
import com.aitutor.shared.web.auth.AuthWebConfiguration;
import com.aitutor.shared.web.auth.JwtAccessTokens;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(LearningApiAuthorization.class)
class LearningSecurityConfiguration {
    @Bean
    AuthRealm authRealm() {
        return AuthRealm.LEARNING;
    }

    @Bean
    JwtAccessTokens jwtAccessTokens(AuthRealm realm, @Value("${aitutor.auth.jwt-key}") String jwtKey) {
        return new JwtAccessTokens(realm, jwtKey, "AITUTOR_AUTH_JWT_KEY");
    }

    @Bean
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
    SecurityFilterChain securityFilterChain(
        HttpSecurity http, JwtAccessTokens jwtTokens, AccessTokens tokens, AuthRealm realm,
        LearningApiAuthorization apiAuthorization,
        @Value("${aitutor.auth.csrf-enabled:true}") boolean csrfEnabled) throws Exception {
        AuthWebConfiguration.configureHttp(http, jwtTokens, tokens, realm, csrfEnabled);
        http.authorizeHttpRequests(apiAuthorization::configure);
        return http.build();
    }
}
