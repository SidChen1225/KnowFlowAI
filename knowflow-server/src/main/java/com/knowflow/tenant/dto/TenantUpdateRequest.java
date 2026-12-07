package com.knowflow.tenant.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record TenantUpdateRequest(

        @NotBlank(message = "工作空间名称不能为空")
        @Size(max = 120, message = "工作空间名称不能超过 120 个字符")
        String name
) {
}
