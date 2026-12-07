package com.knowflow.dashboard.vo;

import java.time.OffsetDateTime;

public record DashboardDocumentVO(
        Long id,
        Long knowledgeBaseId,
        String name,
        String type,
        String status,
        int chunks,
        OffsetDateTime uploadedAt
) {
}
