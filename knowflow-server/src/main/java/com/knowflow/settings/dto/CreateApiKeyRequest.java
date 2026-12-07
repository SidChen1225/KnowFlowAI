package com.knowflow.settings.dto;

import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.OffsetDateTime;
import java.util.List;

public record CreateApiKeyRequest(

        @NotBlank(message = "API Key 名称不能为空")
        @Size(max = 80, message = "名称不能超过 80 个字符")
        String name,

        List<String> scopes,

        @Future(message = "过期时间必须晚于当前时间")
        OffsetDateTime expiresAt
) {
    public CreateApiKeyRequest(String name) {
        this(name, null, null);
    }

    public CreateApiKeyRequest(String name, List<String> scopes) {
        this(name, scopes, null);
    }
}
