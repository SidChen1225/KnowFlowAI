package com.knowflow.settings.enums;

import java.util.Arrays;
import java.util.List;

/**
 * External API key scopes. Keep this intentionally small: API keys are data-plane
 * credentials and must not acquire tenant administration capabilities.
 */
public enum ApiKeyScope {

    CHAT_USE("chat:use"),
    KNOWLEDGE_READ("knowledge:read");

    private final String code;

    ApiKeyScope(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }

    public static List<String> normalize(List<String> requested) {
        if (requested == null || requested.isEmpty()) {
            throw new IllegalArgumentException("API Key 至少需要一个 scope");
        }
        List<String> values = requested.stream()
                .filter(value -> value != null && !value.isBlank())
                .map(String::trim)
                .distinct()
                .toList();
        if (values.isEmpty()) {
            throw new IllegalArgumentException("API Key 至少需要一个有效 scope");
        }
        for (String value : values) {
            if (fromCode(value) == null) {
                throw new IllegalArgumentException("不支持的 API Key scope: " + value);
            }
        }
        return values;
    }

    /**
     * Strictly parses stored scopes. Empty, null, blank, unknown, or partially
     * malformed values return an empty list so authentication fails closed.
     */
    public static List<String> parseStored(String stored) {
        if (stored == null || stored.isBlank()) {
            return List.of();
        }
        List<String> values = Arrays.stream(stored.split(",", -1))
                .map(String::trim)
                .toList();
        if (values.isEmpty() || values.stream().anyMatch(String::isBlank)) {
            return List.of();
        }
        for (String value : values) {
            if (fromCode(value) == null) {
                return List.of();
            }
        }
        return values.stream().distinct().toList();
    }

    private static ApiKeyScope fromCode(String code) {
        for (ApiKeyScope scope : values()) {
            if (scope.code.equals(code)) {
                return scope;
            }
        }
        return null;
    }
}
