package com.knowflow.common.security;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.Date;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtTokenProviderTest {

    private static final String VALID_SECRET = Base64.getEncoder()
            .encodeToString("01234567890123456789012345678901".getBytes(StandardCharsets.UTF_8));
    private static final String OTHER_SECRET = Base64.getEncoder()
            .encodeToString("abcdefghijklmnopqrstuvwxyz123456".getBytes(StandardCharsets.UTF_8));

    @Test
    void createsAndParsesAccessToken() {
        JwtProperties properties = properties(VALID_SECRET);
        JwtTokenProvider provider = new JwtTokenProvider(properties, Clock.systemUTC());
        UUID sessionId = UUID.randomUUID();

        String token = provider.createAccessToken(42L, sessionId);
        JwtTokenProvider.AccessTokenClaims claims = provider.parseAccessToken(token);

        assertThat(claims.userId()).isEqualTo(42L);
        assertThat(claims.sessionId()).isEqualTo(sessionId);
        assertThat(claims.tokenId()).isNotBlank();
        assertThat(claims.expiresAt()).isAfter(claims.issuedAt());
    }

    @Test
    void rejectsExpiredToken() {
        JwtProperties properties = properties(VALID_SECRET);
        JwtTokenProvider pastProvider = new JwtTokenProvider(
                properties,
                Clock.fixed(Instant.now().minus(Duration.ofHours(2)), ZoneOffset.UTC)
        );
        String token = pastProvider.createAccessToken(42L, UUID.randomUUID());

        assertThatThrownBy(() -> new JwtTokenProvider(properties, Clock.systemUTC())
                .parseAccessToken(token))
                .isInstanceOf(JwtTokenProvider.InvalidAccessTokenException.class);
    }

    @Test
    void rejectsWrongSignature() {
        JwtProperties properties = properties(VALID_SECRET);
        JwtProperties otherProperties = properties(OTHER_SECRET);
        String token = new JwtTokenProvider(otherProperties, Clock.systemUTC())
                .createAccessToken(42L, UUID.randomUUID());

        assertThatThrownBy(() -> new JwtTokenProvider(properties, Clock.systemUTC())
                .parseAccessToken(token))
                .isInstanceOf(JwtTokenProvider.InvalidAccessTokenException.class);
    }

    @Test
    void rejectsWrongIssuer() {
        JwtProperties properties = properties(VALID_SECRET);
        String token = manuallyBuild(properties, "other-issuer", properties.getAudience(), "ACCESS");

        assertThatThrownBy(() -> new JwtTokenProvider(properties, Clock.systemUTC())
                .parseAccessToken(token))
                .isInstanceOf(JwtTokenProvider.InvalidAccessTokenException.class);
    }

    @Test
    void rejectsWrongAudience() {
        JwtProperties properties = properties(VALID_SECRET);
        String token = manuallyBuild(properties, properties.getIssuer(), "other-audience", "ACCESS");

        assertThatThrownBy(() -> new JwtTokenProvider(properties, Clock.systemUTC())
                .parseAccessToken(token))
                .isInstanceOf(JwtTokenProvider.InvalidAccessTokenException.class);
    }

    @Test
    void rejectsWrongTokenType() {
        JwtProperties properties = properties(VALID_SECRET);
        String token = manuallyBuild(properties, properties.getIssuer(), properties.getAudience(), "REFRESH");

        assertThatThrownBy(() -> new JwtTokenProvider(properties, Clock.systemUTC())
                .parseAccessToken(token))
                .isInstanceOf(JwtTokenProvider.InvalidAccessTokenException.class);
    }

    @Test
    void rejectsMalformedToken() {
        JwtProperties properties = properties(VALID_SECRET);

        assertThatThrownBy(() -> new JwtTokenProvider(properties, Clock.systemUTC())
                .parseAccessToken("not-a-jwt"))
                .isInstanceOf(JwtTokenProvider.InvalidAccessTokenException.class);
    }

    @Test
    void rejectsShortSigningSecretAtConstruction() {
        JwtProperties properties = properties(VALID_SECRET);
        properties.setSecret(Base64.getEncoder()
                .encodeToString("short".getBytes(StandardCharsets.UTF_8)));

        assertThatThrownBy(() -> new JwtTokenProvider(properties, Clock.systemUTC()))
                .isInstanceOf(IllegalStateException.class);
    }

    private JwtProperties properties(String secret) {
        JwtProperties properties = new JwtProperties();
        properties.setSecret(secret);
        properties.setIssuer("knowflow-server");
        properties.setAudience("knowflow-web");
        properties.setAccessTokenTtl(Duration.ofMinutes(30));
        properties.setRefreshTokenTtl(Duration.ofDays(30));
        return properties;
    }

    private String manuallyBuild(
            JwtProperties properties,
            String issuer,
            String audience,
            String tokenType
    ) {
        Instant now = Instant.now();
        byte[] keyBytes = Base64.getDecoder().decode(properties.getSecret());
        return Jwts.builder()
                .subject("42")
                .id(UUID.randomUUID().toString())
                .issuer(issuer)
                .audience().add(audience).and()
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(Duration.ofMinutes(30))))
                .claim(JwtTokenProvider.CLAIM_TOKEN_TYPE, tokenType)
                .claim(JwtTokenProvider.CLAIM_SESSION_ID, UUID.randomUUID().toString())
                .signWith(Keys.hmacShaKeyFor(keyBytes))
                .compact();
    }
}
