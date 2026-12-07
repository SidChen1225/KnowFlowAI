package com.knowflow.rerank;

import com.knowflow.chat.rag.RagChunk;

import java.util.List;

public record RerankedChunk(
        RagChunk chunk,
        double vectorScore,
        double rerankScore
) {
}
