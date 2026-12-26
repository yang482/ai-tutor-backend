package com.aitutor.app.learning.config;

import com.aitutor.context.account.AccountRole;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AuthorizeHttpRequestsConfigurer;

import java.util.List;

@ConfigurationProperties("aitutor.auth.permit-all")
record LearningApiAuthorization(List<String> get, List<String> post, List<String> anyMethod) {
    void configure(AuthorizeHttpRequestsConfigurer<HttpSecurity>.AuthorizationManagerRequestMatcherRegistry requests) {
        // WebSocket 구독은 연결 후 첫 메시지의 토큰으로 인증한다.
        requests.requestMatchers(HttpMethod.GET, "/api/learning/sessions/*/updates",
            "/api/parent/students/*/sessions/*/updates").permitAll();
        requests.requestMatchers("/api/learning/**").hasRole(AccountRole.STUDENT.name());
        requests.requestMatchers("/api/parent/**").hasRole(AccountRole.PARENT.name());
        requests.requestMatchers("/api/admin/**").denyAll();
        permit(requests, HttpMethod.GET, get);
        permit(requests, HttpMethod.POST, post);
        permit(requests, null, anyMethod);
        requests.anyRequest().authenticated();
    }

    private static void permit(
        AuthorizeHttpRequestsConfigurer<HttpSecurity>.AuthorizationManagerRequestMatcherRegistry requests,
        HttpMethod method, List<String> paths) {
        if (paths != null && !paths.isEmpty()) {
            requests.requestMatchers(method, paths.toArray(String[]::new)).permitAll();
        }
    }
}
