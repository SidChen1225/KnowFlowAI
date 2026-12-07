package com.knowflow.rerank;

import com.knowflow.chat.rag.RagChunk;

import java.util.List;

public record RerankResult(
        List<RerankedChunk> chunks,
        boolean enabled,
        String model,
        String scoreShift
) {
    public List<RagChunk> ragChunks() {
        return chunks.stream().map(RerankedChunk::chunk).toList();
    }
}
