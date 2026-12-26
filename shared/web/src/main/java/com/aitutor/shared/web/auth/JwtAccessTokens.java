package com.aitutor.shared.web.auth;

import com.aitutor.context.account.AccessTokenClaims;
import com.aitutor.context.account.AccessTokenPort;
import com.aitutor.context.account.AuthRealm;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

import javax.crypto.spec.SecretKeySpec;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** HS256 JWT 액세스 토큰. 서버마다 다른 키와 발급처·대상을 사용해 서버 간 토큰을 거부한다. */
public class JwtAccessTokens implements AccessTokenPort {
    private final AuthRealm realm;
    private final JwtEncoder encoder;
    private final JwtDecoder decoder;

    /** @param keyVariable 키가 잘못됐을 때 안내할 환경 변수 이름 */
    public JwtAccessTokens(AuthRealm realm, String jwtKey, String keyVariable) {
        this.realm = realm;
        var key = key(jwtKey, keyVariable);
        this.encoder = NimbusJwtEncoder.withSecretKey(key).algorithm(MacAlgorithm.HS256).build();
        var jwtDecoder = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
        jwtDecoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
            new JwtTimestampValidator(Duration.ZERO),
            new JwtIssuerValidator(realm.issuer()),
            new JwtClaimValidator<List<String>>(JwtClaimNames.AUD, aud -> aud != null
                && aud.contains(realm.audience())),
            new JwtClaimValidator<Instant>(JwtClaimNames.EXP, exp -> exp != null && Instant.now().isBefore(exp)),
            new JwtClaimValidator<String>(JwtClaimNames.SUB, subject -> uuid(subject) != null)));
        this.decoder = jwtDecoder;
    }

    /** 스프링 시큐리티 리소스 서버가 HTTP 요청의 Bearer 토큰을 검증할 때 사용한다. */
    JwtDecoder decoder() {
        return decoder;
    }

    @Override
    public String issue(AccessTokenClaims claims, Instant issuedAt) {
        var jwtClaims = JwtClaimsSet.builder()
            .issuer(realm.issuer())
            .audience(List.of(realm.audience()))
            .subject(claims.accountId().toString())
            .claim("auth_version", claims.authVersion())
            .claim("sid", claims.loginSessionId().toString())
            .issuedAt(issuedAt)
            .expiresAt(claims.expiresAt())
            .id(UUID.randomUUID().toString())
            .build();
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), jwtClaims))
            .getTokenValue();
    }

    @Override
    public Optional<AccessTokenClaims> verify(String token) {
        try {
            return Optional.of(claims(decoder.decode(token)));
        } catch (JwtException invalid) {
            return Optional.empty();
        }
    }

    static AccessTokenClaims claims(Jwt jwt) {
        Long authVersion = jwt.getClaims().get("auth_version") instanceof Number version ? version.longValue() : null;
        return new AccessTokenClaims(UUID.fromString(jwt.getSubject()), authVersion, uuid(jwt.getClaimAsString("sid")),
            jwt.getExpiresAt());
    }

    private static UUID uuid(String value) {
        if (value == null) {
            return null;
        }
        try {
            var parsed = UUID.fromString(value);
            return parsed.toString().equals(value) ? parsed : null;
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    private static SecretKeySpec key(String encoded, String variable) {
        byte[] bytes;
        try {
            bytes = Base64.getDecoder().decode(encoded);
        } catch (IllegalArgumentException e) {
            throw new InvalidJwtKeyException(variable);
        }
        if (bytes.length != 32) {
            throw new InvalidJwtKeyException(variable);
        }
        return new SecretKeySpec(bytes, "HmacSHA256");
    }
}
