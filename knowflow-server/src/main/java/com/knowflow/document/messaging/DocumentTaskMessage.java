package com.knowflow.document.messaging;

import com.knowflow.document.enums.DocumentTaskType;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Metadata-only document task message. File contents, credentials and prompts must
 * never be placed on the broker.
 */
public record DocumentTaskMessage(
        UUID messageId,
        Long taskId,
        Long tenantId,
        Long documentId,
        Long knowledgeBaseId,
        DocumentTaskType taskType,
        String traceId,
        OffsetDateTime createdAt
) {
}
