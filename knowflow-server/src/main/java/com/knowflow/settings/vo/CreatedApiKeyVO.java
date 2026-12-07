package com.knowflow.settings.vo;

import java.time.OffsetDateTime;
import java.util.List;

public record CreatedApiKeyVO(
        Long id,
        String name,
        String prefix,
        String secret,
        List<String> scopes,
        OffsetDateTime expiresAt,
        String createdAt
) {
}
