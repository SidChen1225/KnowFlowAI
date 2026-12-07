package com.knowflow.common.security;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.validation.ValidationAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;

class JwtPropertiesValidationTest {

    private static final String VALID_SECRET = Base64.getEncoder()
            .encodeToString("01234567890123456789012345678901".getBytes(StandardCharsets.UTF_8));

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(ValidationAutoConfiguration.class))
            .withUserConfiguration(PropertyConfig.class);

    @Test
    void missingSecretFailsContextStartup() {
        contextRunner.run(context -> assertThat(context).hasFailed());
    }

    @Test
    void shortSecretFailsContextStartup() {
        String shortSecret = Base64.getEncoder()
                .encodeToString("too-short".getBytes(StandardCharsets.UTF_8));

        contextRunner
                .withPropertyValues("knowflow.security.jwt.secret=" + shortSecret)
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void invalidBase64SecretFailsContextStartup() {
        contextRunner
                .withPropertyValues("knowflow.security.jwt.secret=not-base64!")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void validSecretBindsSuccessfully() {
        contextRunner
                .withPropertyValues("knowflow.security.jwt.secret=" + VALID_SECRET)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBean(JwtProperties.class).isSecretStrong()).isTrue();
                });
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(JwtProperties.class)
    static class PropertyConfig {
    }
}
