package com.knowflow.rerank;

import com.knowflow.chat.rag.RagChunk;

import java.util.List;

public interface RerankProvider {
    String model();

    boolean local();

    List<RerankScore> rerank(String query, List<RagChunk> chunks, int topN);
}
