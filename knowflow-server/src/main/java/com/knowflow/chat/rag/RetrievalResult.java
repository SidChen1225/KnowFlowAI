package com.knowflow.chat.rag;

import java.util.List;

public record RetrievalResult(
        List<RagChunk> chunks,
        int recalledRawCount,
        int aclFilteredCount,
        String embeddingModel,
        long embeddingLatencyMs,
        String sqlFilter
) {
}
