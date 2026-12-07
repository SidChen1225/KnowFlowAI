package com.knowflow.application.vo;

import com.knowflow.application.enums.ApplicationType;

import java.time.OffsetDateTime;
import java.util.List;

public record ApplicationVO(
        Long id,
        String name,
        ApplicationType type,
        String description,
        String systemPrompt,
        String llmModel,
        String rerankModel,
        boolean published,
        List<Long> knowledgeBaseIds,
        List<String> knowledgeBaseNames,
        Long createdBy,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {
}
