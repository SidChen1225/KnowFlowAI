package com.knowflow.tenant.context;

import com.knowflow.tenant.enums.TenantRole;

import java.util.Set;

/**
 * Validated request-scoped workspace context. It is created only after the current
 * user's active membership and active tenant have both been confirmed.
 */
public record TenantContext(
        Long tenantId,
        String tenantName,
        Long userId,
        TenantRole role,
        Set<String> permissions,
        Long apiKeyId
) {
    public boolean apiKeyRequest() {
        return apiKeyId != null;
    }
}
