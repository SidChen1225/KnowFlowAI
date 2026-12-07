package com.knowflow.application.dto;

import com.knowflow.application.enums.ApplicationType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

public record ApplicationRequest(

        @NotBlank(message = "应用名称不能为空")
        @Size(max = 80, message = "应用名称不能超过 80 个字符")
        String name,

        @NotNull(message = "应用类型不能为空")
        ApplicationType type,

        @Size(max = 500, message = "描述不能超过 500 个字符")
        String description,

        @Size(max = 4000, message = "系统提示词不能超过 4000 个字符")
        String systemPrompt,

        @Size(max = 120, message = "LLM 模型名过长")
        String llmModel,

        @Size(max = 120, message = "Rerank 模型名过长")
        String rerankModel,

        List<Long> knowledgeBaseIds
) {
}
