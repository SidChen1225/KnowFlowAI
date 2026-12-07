package com.knowflow.knowledge.dto;

import com.knowflow.knowledge.enums.KnowledgeVisibility;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.List;

public record KnowledgeBaseCreateRequest(

        @NotBlank(message = "知识库名称不能为空")
        @Size(max = 80, message = "知识库名称不能超过 80 个字符")
        String name,

        @Size(max = 500, message = "描述不能超过 500 个字符")
        String description,

        KnowledgeVisibility visibility,

        String embeddingModel,

        @Min(value = 128, message = "chunkSize 不能小于 128")
        @Max(value = 2048, message = "chunkSize 不能大于 2048")
        Integer chunkSize,

        @Min(value = 0, message = "chunkOverlap 不能为负数")
        Integer chunkOverlap,

        List<Long> departmentIds
) {
}
