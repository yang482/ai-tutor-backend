package com.aitutor.shared.web.cors;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.web.servlet.config.annotation.CorsRegistry;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class WebOriginPolicyTests {
    private static final String EXPLICIT = "https://learning.example";
    private static final String OTHER = "https://another.example";

    @ParameterizedTest
    @ValueSource(strings = {"", "default", "dev", "prod", "local,default", "local,dev", "local,prod"})
    void outsideLocalUsesOnlyExplicitOriginsEvenWhenAllowAllIsSet(String profiles) {
        var environment = new MockEnvironment();
        if (profiles.isEmpty()) {
            environment.setDefaultProfiles("local");
        } else {
            environment.setActiveProfiles(profiles.split(","));
        }
        var policy = new WebOriginPolicy(environment, true, List.of(EXPLICIT, "*", "*/"));
        assertThat(policy.allows(EXPLICIT)).isTrue();
        assertThat(policy.allows(OTHER)).isFalse();
        assertThat(corsOrigin(policy, OTHER)).isNull();
        assertThat(corsOrigin(policy, EXPLICIT)).isEqualTo(EXPLICIT);
        assertThat(corsOrigin(new WebOriginPolicy(environment, true, List.of()), OTHER)).isNull();
    }

    @Test
    void localRequiresOptInAndSupportsAnAiProfile() {
        var environment = new MockEnvironment();
        environment.setActiveProfiles("local", "openai");
        var defaultPolicy = new WebOriginPolicy(environment, false, List.of());
        assertThat(defaultPolicy.allows(OTHER)).isFalse();
        assertThat(corsOrigin(defaultPolicy, OTHER)).isNull();

        var optedIn = new WebOriginPolicy(environment, true, List.of());
        assertThat(optedIn.allows(OTHER)).isTrue();
        assertThat(corsOrigin(optedIn, OTHER)).isEqualTo(OTHER);
    }

    private static String corsOrigin(WebOriginPolicy policy, String origin) {
        var registry = new TestCorsRegistry();
        policy.addCorsMappings(registry);
        return registry.checkOrigin(origin);
    }

    private static class TestCorsRegistry extends CorsRegistry {
        String checkOrigin(String origin) {
            var mapping = getCorsConfigurations().get("/api/**");
            return mapping == null ? null : mapping.checkOrigin(origin);
        }
    }
}
