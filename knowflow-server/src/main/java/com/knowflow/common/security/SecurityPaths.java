package com.knowflow.common.security;

/**
 * Single source of truth for endpoints that do not require authentication and for
 * paths where the JWT filter should not run.
 */
public final class SecurityPaths {

    private SecurityPaths() {
    }

    public static final String[] PUBLIC = {
            "/api/v1/auth/register",
            "/api/v1/auth/login",
            "/api/v1/auth/refresh",
            "/api/v1/system/health",
            "/api/v1/system/info",
            "/actuator/health",
            "/actuator/health/**",
            "/actuator/info",
            "/v3/api-docs",
            "/v3/api-docs/**",
            "/swagger-ui.html",
            "/swagger-ui/**",
            "/error",
            "/favicon.ico"
    };

    public static boolean isJwtIgnored(String path) {
        if (path == null) {
            return false;
        }
        return path.equals("/api/v1/auth/register")
                || path.equals("/api/v1/auth/login")
                || path.equals("/api/v1/auth/refresh")
                || path.equals("/api/v1/system/health")
                || path.equals("/api/v1/system/info")
                || path.equals("/actuator/health")
                || path.startsWith("/actuator/health/")
                || path.equals("/actuator/info")
                || path.equals("/v3/api-docs")
                || path.startsWith("/v3/api-docs/")
                || path.equals("/swagger-ui.html")
                || path.startsWith("/swagger-ui/")
                || path.equals("/error")
                || path.equals("/favicon.ico");
    }

    /**
     * Paths that are user-level or public and therefore do not consume the optional
     * X-Tenant-Id header. /auth/me intentionally remains tenant-aware so a valid
     * header can populate the current workspace.
     */
    public static boolean isTenantContextIgnored(String path) {
        if (path == null) {
            return true;
        }
        return path.equals("/api/v1/auth/register")
                || path.equals("/api/v1/auth/login")
                || path.equals("/api/v1/auth/refresh")
                || path.equals("/api/v1/auth/logout")
                || path.equals("/api/v1/tenants")
                || path.equals("/api/v1/tenants/")
                || path.equals("/api/v1/tenants/switch")
                || path.equals("/api/v1/tenants/members/invitations/accept")
                || path.equals("/api/v1/system/health")
                || path.equals("/api/v1/system/info")
                || path.equals("/actuator/health")
                || path.startsWith("/actuator/health/")
                || path.equals("/actuator/info")
                || path.equals("/v3/api-docs")
                || path.startsWith("/v3/api-docs/")
                || path.equals("/swagger-ui.html")
                || path.startsWith("/swagger-ui/")
                || path.equals("/error")
                || path.equals("/favicon.ico");
    }
}
