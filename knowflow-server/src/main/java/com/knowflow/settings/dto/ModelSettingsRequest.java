package com.knowflow.settings.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ModelSettingsRequest(
        @NotBlank(message = "LLM 模型不能为空")
        @Size(max = 120)
        String llmModel,

        @Size(max = 300)
        String llmEndpoint,

        @Min(0) @Max(2)
        double llmTemperature,

        @Min(1) @Max(32768)
        int llmMaxTokens,

        boolean rerankEnabled,

        @Size(max = 120)
        String rerankModel,

        @Min(0) @Max(1)
        double rerankScoreThreshold,

        @Min(1) @Max(20)
        int topK,

        @Min(128) @Max(2048)
        int chunkSize,

        @Min(0) @Max(2047)
        int chunkOverlap
) {
}
