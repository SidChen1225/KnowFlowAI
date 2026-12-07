package com.knowflow.chat.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.List;

public record ChatRequest(
        Long conversationId,
        Long applicationId,

        @NotBlank(message = "问题不能为空")
        @Size(max = 2000, message = "问题不能超过 2000 字")
        String question,

        List<Long> kbIds,
        Boolean rerankEnabled
) {
}
