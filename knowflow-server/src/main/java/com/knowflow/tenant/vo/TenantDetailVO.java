package com.knowflow.tenant.vo;

import com.knowflow.tenant.enums.TenantPlan;
import com.knowflow.tenant.enums.TenantRole;
import com.knowflow.tenant.enums.TenantStatus;

import java.util.List;

public record TenantDetailVO(
        Long id,
        String name,
        String slug,
        String industry,
        TenantPlan plan,
        TenantStatus status,
        TenantRole role,
        List<String> permissions,
        Long ownerUserId
) {
}
