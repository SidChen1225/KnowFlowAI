package com.knowflow.document.vo;

import com.knowflow.document.enums.DocumentStage;
import com.knowflow.document.enums.DocumentStatus;

import java.time.OffsetDateTime;

public record DocumentVO(
        Long id,
        Long knowledgeBaseId,
        String knowledgeBaseName,
        String fileName,
        String fileExt,
        String mimeType,
        Long fileSize,
        DocumentStatus status,
        DocumentStage currentStage,
        int stageStep,
        int progress,
        Integer pageCount,
        Integer chunkCount,
        String errorCode,
        String errorMessage,
        Long createdBy,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt,
        OffsetDateTime processedAt,
        Long documentGroupId,
        Integer versionNumber,
        String lifecycleStatus,
        boolean currentPublished
) {
}
