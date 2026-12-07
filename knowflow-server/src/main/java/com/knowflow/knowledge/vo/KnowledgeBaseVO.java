package com.knowflow.knowledge.vo;

import com.knowflow.knowledge.enums.KnowledgeBaseStatus;
import com.knowflow.knowledge.enums.KnowledgeVisibility;

import java.time.OffsetDateTime;
import java.util.List;

public record KnowledgeBaseVO(
        Long id,
        String name,
        String description,
        KnowledgeVisibility visibility,
        String embeddingModel,
        Integer embeddingDimension,
        Integer chunkSize,
        Integer chunkOverlap,
        KnowledgeBaseStatus status,
        long documentCount,
        long chunkCount,
        List<Long> departmentIds,
        Long createdBy,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {
}
