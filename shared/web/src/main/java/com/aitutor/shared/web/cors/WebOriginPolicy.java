package com.aitutor.shared.web.cors;

import com.aitutor.shared.web.auth.AuthController;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.Collections;
import java.util.List;

/**
 * 앱의 브라우저 오리진 허용 목록. 모든 {@code /api/**} HTTP 요청의 CORS와 WebSocket 업그레이드의 Origin 검사에 함께 쓴다.
 */
@Component
public class WebOriginPolicy implements WebMvcConfigurer {
    private final boolean allowAll;
    private final List<String> origins;

    public WebOriginPolicy(Environment environment,
        @Value("${aitutor.web.allow-all-origins:false}") boolean requested,
        @Value("${aitutor.web.allowed-origins:}") List<String> origins) {
        var activeProfiles = List.of(environment.getActiveProfiles());
        this.allowAll = requested && activeProfiles.contains("local")
            && Collections.disjoint(activeProfiles, List.of("default", "dev", "prod"));
        this.origins = origins.stream()
            .map(String::strip)
            .filter(origin -> !origin.isEmpty() && !origin.contains("*"))
            .toList();
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        if (!allowAll && origins.isEmpty()) {
            return;
        }
        var registration = registry.addMapping("/api/**");
        if (allowAll) {
            registration.allowedOriginPatterns("*");
        } else {
            registration.allowedOrigins(origins.toArray(String[]::new));
        }
        registration
            .allowedMethods("GET", "POST", "PUT", "PATCH", "DELETE")
            .allowedHeaders("Content-Type", "Authorization", AuthController.WEB_HEADER, "X-XSRF-TOKEN")
            .exposedHeaders("Location")
            .allowCredentials(true);
    }

    public boolean allows(String origin) {
        return allowAll || origins.contains(origin);
    }
}
