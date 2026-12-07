package com.knowflow.tenant.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record TenantSwitchRequest(

        @NotNull(message = "tenantId 不能为空")
        @Positive(message = "tenantId 必须为正数")
        Long tenantId
) {
}
