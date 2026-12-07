package com.knowflow.ai.integration.springai.dto;

public record SpringAiDemoResponse(
        boolean success,
        String model,
        String content,
        Integer promptTokens,
        Integer completionTokens,
        Integer totalTokens,
        String usageSource
) {
}
