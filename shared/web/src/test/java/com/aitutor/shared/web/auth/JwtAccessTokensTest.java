package com.aitutor.shared.web.auth;

import com.aitutor.context.account.AuthRealm;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

class JwtAccessTokensTest {
    @ParameterizedTest
    @ValueSource(strings = {"", "c2hvcnQ=", "not base64!"})
    void namesTheVariableWithoutLeakingTheKey(String key) {
        var failure = catchThrowableOfType(InvalidJwtKeyException.class,
            () -> new JwtAccessTokens(AuthRealm.ADMIN, key, "SOME_JWT_KEY"));

        var analysis = new InvalidJwtKeyFailureAnalyzer().analyze(new IllegalStateException(failure));
        assertThat(analysis.getDescription()).contains("SOME_JWT_KEY");
        assertThat(analysis.getAction()).contains("SOME_JWT_KEY", "openssl rand -base64 32");
        if (!key.isEmpty()) {
            assertThat(analysis.getDescription() + analysis.getAction()).doesNotContain(key);
        }
    }

    @Test
    void acceptsA32ByteKey() {
        assertThatCode(() -> new JwtAccessTokens(AuthRealm.ADMIN,
            Base64.getEncoder().encodeToString(new byte[32]), "SOME_JWT_KEY")).doesNotThrowAnyException();
    }
}
