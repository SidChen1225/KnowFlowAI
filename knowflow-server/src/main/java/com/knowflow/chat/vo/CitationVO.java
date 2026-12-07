package com.knowflow.chat.vo;

public record CitationVO(
        int index,
        Long knowledgeBaseId,
        String docId,
        String docName,
        String kbName,
        String page,
        String vectorScore,
        String rerankScore,
        String snippet,
        Long documentGroupId,
        Integer versionNumber
) {
}
