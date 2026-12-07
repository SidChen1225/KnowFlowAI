package com.knowflow.chat.service;

import com.knowflow.application.entity.AiApplication;
import com.knowflow.chat.entity.ChatConversation;
import com.knowflow.chat.entity.ChatMessage;
import com.knowflow.chat.rag.RetrievalResult;
import com.knowflow.rerank.RerankResult;

public record ChatStreamSession(
        Long tenantId,
        Long userId,
        ChatConversation conversation,
        ChatMessage assistantMessage,
        RetrievalResult retrieval,
        RerankResult rerank,
        AiApplication application,
        String prompt,
        String question,
        String llmModel,
        double llmTemperature,
        int llmMaxTokens,
        long startedAtNanos
) {
}
