package com.knowflow.knowledge.dto;

import com.knowflow.knowledge.enums.KnowledgeVisibility;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.List;

public record KnowledgeBaseUpdateRequest(

        @NotBlank(message = "知识库名称不能为空")
        @Size(max = 80, message = "知识库名称不能超过 80 个字符")
        String name,

        @Size(max = 500, message = "描述不能超过 500 个字符")
        String description,

        KnowledgeVisibility visibility,

        List<Long> departmentIds
) {
}
