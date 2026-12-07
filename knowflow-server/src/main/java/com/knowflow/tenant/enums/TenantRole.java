package com.knowflow.tenant.enums;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/**
 * Tenant roles and their capability matrix. Rank and permission checks are kept
 * here so member/invitation services do not duplicate ad-hoc role comparisons.
 */
public enum TenantRole {

    OWNER(4, EnumSet.allOf(TenantPermission.class)),
    ADMIN(3, EnumSet.of(
            TenantPermission.TENANT_READ,
            TenantPermission.TENANT_UPDATE,
            TenantPermission.MEMBER_READ,
            TenantPermission.MEMBER_INVITE,
            TenantPermission.MEMBER_ROLE,
            TenantPermission.MEMBER_STATUS,
            TenantPermission.MEMBER_DEPARTMENT,
            TenantPermission.MEMBER_REMOVE,
            TenantPermission.DEPARTMENT_READ,
            TenantPermission.DEPARTMENT_CREATE,
            TenantPermission.KNOWLEDGE_READ,
            TenantPermission.KNOWLEDGE_MANAGE,
            TenantPermission.DOCUMENT_MANAGE,
            TenantPermission.APPLICATION_MANAGE,
            TenantPermission.USAGE_READ,
            TenantPermission.CHAT_USE
    )),
    KNOWLEDGE_MANAGER(2, EnumSet.of(
            TenantPermission.TENANT_READ,
            TenantPermission.MEMBER_READ,
            TenantPermission.DEPARTMENT_READ,
            TenantPermission.KNOWLEDGE_READ,
            TenantPermission.KNOWLEDGE_MANAGE,
            TenantPermission.DOCUMENT_MANAGE,
            TenantPermission.APPLICATION_MANAGE,
            TenantPermission.USAGE_READ,
            TenantPermission.CHAT_USE
    )),
    MEMBER(1, EnumSet.of(
            TenantPermission.TENANT_READ,
            TenantPermission.MEMBER_READ,
            TenantPermission.DEPARTMENT_READ,
            TenantPermission.KNOWLEDGE_READ,
            TenantPermission.CHAT_USE
    ));

    private final int rank;
    private final Set<TenantPermission> permissions;

    TenantRole(int rank, Set<TenantPermission> permissions) {
        this.rank = rank;
        this.permissions = Collections.unmodifiableSet(EnumSet.copyOf(permissions));
    }

    public int getRank() {
        return rank;
    }

    public Set<TenantPermission> getPermissions() {
        return permissions;
    }

    public boolean hasPermission(TenantPermission permission) {
        return permissions.contains(permission);
    }

    /**
     * Invitation scope: OWNER may invite ADMIN and below; ADMIN may invite only
     * KNOWLEDGE_MANAGER/MEMBER. OWNER can never be invited.
     */
    public boolean canInvite(TenantRole target) {
        return target != OWNER && this.rank > target.rank;
    }

    /**
     * Role-management scope. ADMIN cannot manage peers or OWNER; only OWNER may
     * touch an OWNER row (subject to the last-owner rule in the service).
     */
    public boolean canManage(TenantRole target) {
        return this == OWNER || (this == ADMIN && target.rank < ADMIN.rank);
    }
}
