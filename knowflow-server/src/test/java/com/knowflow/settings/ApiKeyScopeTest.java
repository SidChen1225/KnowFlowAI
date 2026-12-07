package com.knowflow.settings;

import com.knowflow.settings.enums.ApiKeyScope;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ApiKeyScopeTest {

    @Test
    void normalizeRejectsMissingEmptyAndUnknownScopes() {
        assertThatThrownBy(() -> ApiKeyScope.normalize(null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ApiKeyScope.normalize(List.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ApiKeyScope.normalize(List.of("  ")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ApiKeyScope.normalize(List.of("admin:all")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void normalizeDeduplicatesKnownScopes() {
        assertThat(ApiKeyScope.normalize(List.of(
                "chat:use", "chat:use", "knowledge:read"
        ))).containsExactly("chat:use", "knowledge:read");
    }

    @Test
    void parseStoredFailsClosedForNullBlankUnknownAndMalformedValues() {
        assertThat(ApiKeyScope.parseStored(null)).isEmpty();
        assertThat(ApiKeyScope.parseStored("")).isEmpty();
        assertThat(ApiKeyScope.parseStored("   ")).isEmpty();
        assertThat(ApiKeyScope.parseStored("unknown")).isEmpty();
        assertThat(ApiKeyScope.parseStored("chat:use,unknown")).isEmpty();
        assertThat(ApiKeyScope.parseStored("chat:use,")).isEmpty();
        assertThat(ApiKeyScope.parseStored("chat:use,,knowledge:read")).isEmpty();
    }

    @Test
    void parseStoredKeepsOnlyExplicitValidScopes() {
        assertThat(ApiKeyScope.parseStored("knowledge:read")).containsExactly("knowledge:read");
        assertThat(ApiKeyScope.parseStored("chat:use, knowledge:read"))
                .containsExactly("chat:use", "knowledge:read");
    }
}
