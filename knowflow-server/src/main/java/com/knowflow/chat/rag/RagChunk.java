package com.knowflow.chat.rag;

public record RagChunk(
        Long chunkId,
        Long documentId,
        Long knowledgeBaseId,
        Integer pageNumber,
        String content,
        String documentName,
        String knowledgeBaseName,
        double score,
        Long documentGroupId,
        Integer versionNumber
) {
}
