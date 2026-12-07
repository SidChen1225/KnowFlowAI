package com.knowflow.system.vo;

import java.time.OffsetDateTime;

public record SystemHealthVO(
        String status,
        String database,
        String redis,
        String vectorExtension,
        String embeddingColumn,
        int embeddingDimension,
        OffsetDateTime checkedAt
) {
}
