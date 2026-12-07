package com.knowflow.dashboard.vo;

import com.knowflow.knowledge.enums.KnowledgeBaseStatus;
import com.knowflow.knowledge.enums.KnowledgeVisibility;

import java.time.OffsetDateTime;

public record DashboardKbVO(
        Long id,
        String name,
        KnowledgeVisibility visibility,
        KnowledgeBaseStatus status,
        long documentCount,
        long chunkCount,
        OffsetDateTime updatedAt
) {
}
