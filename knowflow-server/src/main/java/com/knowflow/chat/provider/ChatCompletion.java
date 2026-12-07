package com.knowflow.chat.provider;

public record ChatCompletion(
        String content,
        String model,
        int inputTokens,
        int outputTokens,
        boolean local
) {
}
