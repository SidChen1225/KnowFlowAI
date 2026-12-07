package com.knowflow.settings.vo;

import java.util.List;

public record ModelSettingsVO(
        String llmModel,
        String llmEndpoint,
        double llmTemperature,
        int llmMaxTokens,
        List<ModelOptionVO> llmOptions,
        boolean rerankEnabled,
        String rerankModel,
        double rerankScoreThreshold,
        List<ModelOptionVO> rerankOptions,
        List<ModelOptionVO> embeddingOptions,
        int topK,
        int chunkSize,
        int chunkOverlap,
        String updatedAt
) {
    public record ModelOptionVO(
            String id,
            String name,
            String provider,
            String contextWindow,
            String description,
            Integer dimension,
            boolean recommended
    ) {
    }
}
