package com.knowflow.chat.provider;

import com.knowflow.chat.rag.RagChunk;

import java.util.List;

public record ChatRequestContext(
        String question,
        String prompt,
        List<RagChunk> chunks,
        Double temperature,
        Integer maxTokens
) {
    public ChatRequestContext(String question, String prompt, List<RagChunk> chunks) {
        this(question, prompt, chunks, null, null);
    }
}
