package com.knowflow.document.vo;

import com.knowflow.document.enums.DocumentStatus;

import java.time.OffsetDateTime;

public record DocumentVersionVO(
        Long id,
        Long documentGroupId,
        Integer versionNumber,
        String fileName,
        DocumentStatus status,
        String lifecycleStatus,
        boolean currentPublished,
        Long createdBy,
        OffsetDateTime createdAt,
        OffsetDateTime publishedAt,
        Integer chunkCount
) {
}
