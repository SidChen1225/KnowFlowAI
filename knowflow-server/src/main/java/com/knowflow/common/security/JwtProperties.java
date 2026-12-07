package com.knowflow.common.security;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;
import java.util.Base64;

/**
 * JWT settings. The signing secret is intentionally required from the environment;
 * there is no production default in source code.
 */
@Getter
@Setter
@Validated
@ConfigurationProperties(prefix = "knowflow.security.jwt")
public class JwtProperties {

    /**
     * Base64-encoded HMAC key. Must decode to at least 32 bytes.
     */
    @NotBlank
    private String secret;

    @NotBlank
    private String issuer = "knowflow-server";

    @NotBlank
    private String audience = "knowflow-web";

    @NotNull
    private Duration accessTokenTtl = Duration.ofMinutes(30);

    @NotNull
    private Duration refreshTokenTtl = Duration.ofDays(30);

    @AssertTrue(message = "JWT_SECRET must be valid Base64 and decode to at least 32 bytes")
    public boolean isSecretStrong() {
        if (secret == null || secret.isBlank()) {
            return false;
        }
        try {
            return Base64.getDecoder().decode(secret).length >= 32;
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    @AssertTrue(message = "JWT token TTLs must be positive")
    public boolean isTtlValid() {
        return accessTokenTtl != null
                && refreshTokenTtl != null
                && !accessTokenTtl.isZero()
                && !accessTokenTtl.isNegative()
                && !refreshTokenTtl.isZero()
                && !refreshTokenTtl.isNegative();
    }
}
