package com.knowflow.chat.vo;

public record PipelineTraceVO(
        String tenantId,
        String queryCleaned,
        String embeddingModel,
        String embeddingLatency,
        String sqlFilter,
        int recalledRawCount,
        int aclFilteredCount,
        boolean rerankEnabled,
        String rerankModel,
        String rerankScoreShift,
        String llmModel,
        String totalLatency,
        String assembledPrompt
) {
}
