package com.knowflow.ai.integration.springai.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record SpringAiDemoRequest(
        @NotBlank(message = "message 不能为空")
        @Size(max = 12000, message = "message 不能超过 12000 字")
        String message
) {
}
