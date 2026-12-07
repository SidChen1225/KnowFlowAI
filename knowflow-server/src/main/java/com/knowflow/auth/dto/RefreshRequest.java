package com.knowflow.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RefreshRequest(

        @NotBlank(message = "refreshToken 不能为空")
        @Size(max = 256, message = "refreshToken 格式不正确")
        String refreshToken
) {
}
