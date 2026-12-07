package com.knowflow.tenant.context;

import com.knowflow.common.exception.BusinessException;
import com.knowflow.common.exception.ErrorCode;

/**
 * Request-scoped tenant holder. It is cleared in TenantContextFilter finally and is
 * intentionally not InheritableThreadLocal: async workers must receive a tenant id
 * explicitly.
 */
public final class TenantContextHolder {

    private static final ThreadLocal<TenantContext> CURRENT = new ThreadLocal<>();

    private TenantContextHolder() {
    }

    public static void set(TenantContext context) {
        CURRENT.set(context);
    }

    public static TenantContext get() {
        return CURRENT.get();
    }

    public static TenantContext require() {
        TenantContext context = CURRENT.get();
        if (context == null) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "请先选择工作空间");
        }
        return context;
    }

    public static void clear() {
        CURRENT.remove();
    }
}
