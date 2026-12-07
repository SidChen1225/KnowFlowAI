package com.knowflow.tenant.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record TenantCreateRequest(

        @NotBlank(message = "工作空间名称不能为空")
        @Size(max = 120, message = "工作空间名称不能超过 120 个字符")
        String name,

        @Size(max = 80, message = "行业名称不能超过 80 个字符")
        String industry
) {
}
