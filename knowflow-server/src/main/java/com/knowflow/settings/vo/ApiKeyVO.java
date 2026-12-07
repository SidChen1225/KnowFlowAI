package com.knowflow.settings.vo;

import java.time.OffsetDateTime;
import java.util.List;

public record ApiKeyVO(
        Long id,
        String name,
        String prefix,
        String maskedSecret,
        List<String> scopes,
        long callCount,
        OffsetDateTime createdAt,
        OffsetDateTime lastUsedAt,
        OffsetDateTime expiresAt,
        String status
) {
}
