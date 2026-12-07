package com.knowflow.chat.vo;

import java.time.OffsetDateTime;
import java.util.List;

public record ChatMessageVO(
        Long id,
        String role,
        String content,
        String status,
        String model,
        Integer inputTokens,
        Integer outputTokens,
        Integer latencyMs,
        String errorMessage,
        OffsetDateTime createdAt,
        List<CitationVO> citations
) {
}
