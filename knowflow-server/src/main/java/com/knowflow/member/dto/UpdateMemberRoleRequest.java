package com.knowflow.member.dto;

import com.knowflow.tenant.enums.TenantRole;
import jakarta.validation.constraints.NotNull;

public record UpdateMemberRoleRequest(
        @NotNull(message = "角色不能为空")
        TenantRole role
) {
}
