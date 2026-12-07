package com.knowflow.auth.vo;

import com.knowflow.tenant.enums.TenantPlan;
import com.knowflow.tenant.enums.TenantRole;

import java.util.List;

public record WorkspaceVO(
        Long id,
        String name,
        String slug,
        TenantPlan plan,
        TenantRole role,
        List<String> permissions
) {
}
