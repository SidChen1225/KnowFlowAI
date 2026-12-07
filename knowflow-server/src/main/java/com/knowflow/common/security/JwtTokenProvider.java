package com.knowflow.common.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.security.core.AuthenticationException;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.UUID;

/**
 * Creates and validates short-lived Access Tokens. Tenant/role data is deliberately
 * absent: those are loaded per request after membership validation.
 */
@Component
public class JwtTokenProvider {

    public static final String TOKEN_TYPE_ACCESS = "ACCESS";
    public static final String CLAIM_TOKEN_TYPE = "token_type";
    public static final String CLAIM_SESSION_ID = "sid";

    private final JwtProperties properties;
    private final Clock clock;
    private final SecretKey signingKey;

    public JwtTokenProvider(JwtProperties properties, Clock clock) {
        this.properties = properties;
        this.clock = clock;
        this.signingKey = buildSigningKey(properties.getSecret());
    }

    public String createAccessToken(Long userId, UUID sessionId) {
        Instant issuedAt = clock.instant();
        Instant expiresAt = issuedAt.plus(properties.getAccessTokenTtl());

        return Jwts.builder()
                .subject(Long.toString(userId))
                .id(UUID.randomUUID().toString())
                .issuer(properties.getIssuer())
                .audience().add(properties.getAudience()).and()
                .issuedAt(Date.from(issuedAt))
                .expiration(Date.from(expiresAt))
                .claim(CLAIM_TOKEN_TYPE, TOKEN_TYPE_ACCESS)
                .claim(CLAIM_SESSION_ID, sessionId.toString())
                .signWith(signingKey)
                .compact();
    }

    /**
     * Validates signature, expiry, issuer, audience and token type.
     *
     * @throws InvalidAccessTokenException for any invalid or expired token
     */
    public AccessTokenClaims parseAccessToken(String token) {
        if (token == null || token.isBlank()) {
            throw new InvalidAccessTokenException("Access token is missing");
        }

        try {
            Claims claims = Jwts.parser()
                    .verifyWith(signingKey)
                    .requireIssuer(properties.getIssuer())
                    .requireAudience(properties.getAudience())
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();

            String tokenType = claims.get(CLAIM_TOKEN_TYPE, String.class);
            if (!TOKEN_TYPE_ACCESS.equals(tokenType)) {
                throw new InvalidAccessTokenException("Unexpected token type");
            }

            String subject = claims.getSubject();
            String sessionId = claims.get(CLAIM_SESSION_ID, String.class);
            if (subject == null || sessionId == null
                    || claims.getId() == null
                    || claims.getIssuedAt() == null
                    || claims.getExpiration() == null) {
                throw new InvalidAccessTokenException("Access token is missing required claims");
            }

            Long userId = Long.valueOf(subject);
            UUID parsedSessionId = UUID.fromString(sessionId);
            if (userId <= 0) {
                throw new InvalidAccessTokenException("Invalid subject");
            }

            return new AccessTokenClaims(
                    userId,
                    parsedSessionId,
                    claims.getId(),
                    claims.getIssuedAt().toInstant(),
                    claims.getExpiration().toInstant()
            );
        } catch (InvalidAccessTokenException ex) {
            throw ex;
        } catch (JwtException | IllegalArgumentException ex) {
            throw new InvalidAccessTokenException("Access token is invalid or expired", ex);
        }
    }

    public long accessTokenTtlSeconds() {
        return properties.getAccessTokenTtl().toSeconds();
    }

    private static SecretKey buildSigningKey(String secret) {
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException("JWT_SECRET is required");
        }
        byte[] keyBytes;
        try {
            keyBytes = Base64.getDecoder().decode(secret.getBytes(StandardCharsets.UTF_8));
        } catch (IllegalArgumentException ex) {
            throw new IllegalStateException("JWT_SECRET must be valid Base64", ex);
        }
        if (keyBytes.length < 32) {
            throw new IllegalStateException("JWT_SECRET must decode to at least 32 bytes");
        }
        return Keys.hmacShaKeyFor(keyBytes);
    }

    public record AccessTokenClaims(
            Long userId,
            UUID sessionId,
            String tokenId,
            Instant issuedAt,
            Instant expiresAt
    ) {
    }

    public static class InvalidAccessTokenException extends AuthenticationException {
        public InvalidAccessTokenException(String message) {
            super(message);
        }

        public InvalidAccessTokenException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
