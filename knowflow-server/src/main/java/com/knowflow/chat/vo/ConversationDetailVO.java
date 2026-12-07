package com.knowflow.chat.vo;

import java.time.OffsetDateTime;
import java.util.List;

public record ConversationDetailVO(
        Long id,
        String title,
        int messageCount,
        OffsetDateTime lastMessageAt,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt,
        List<ChatMessageVO> messages
) {
}
