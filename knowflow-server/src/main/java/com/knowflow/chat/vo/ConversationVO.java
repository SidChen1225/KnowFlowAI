package com.knowflow.chat.vo;

import java.time.OffsetDateTime;

public record ConversationVO(
        Long id,
        String title,
        int messageCount,
        OffsetDateTime lastMessageAt,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {
}
