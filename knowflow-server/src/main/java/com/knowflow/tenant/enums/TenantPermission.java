package com.knowflow.tenant.enums;

/**
 * Centralized permission codes used as Spring Security authorities.
 * Roles map to these permissions in {@link TenantRole}.
 */
public enum TenantPermission {

    TENANT_READ("tenant:read"),
    TENANT_UPDATE("tenant:update"),

    MEMBER_READ("member:read"),
    MEMBER_INVITE("member:invite"),
    MEMBER_ROLE("member:role"),
    MEMBER_STATUS("member:status"),
    MEMBER_DEPARTMENT("member:department"),
    MEMBER_REMOVE("member:remove"),

    DEPARTMENT_READ("department:read"),
    DEPARTMENT_CREATE("department:create"),

    KNOWLEDGE_READ("knowledge:read"),
    KNOWLEDGE_MANAGE("knowledge:manage"),
    DOCUMENT_MANAGE("document:manage"),

    APPLICATION_MANAGE("application:manage"),
    USAGE_READ("usage:read"),
    SETTINGS_MANAGE("settings:manage"),
    CHAT_USE("chat:use");

    private final String code;

    TenantPermission(String code) {
        this.code = code;
    }

    public String getCode() {
        return code;
    }
}
