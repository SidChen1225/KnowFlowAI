package com.knowflow.tenant.web;

import com.knowflow.common.exception.BusinessException;
import com.knowflow.common.exception.ErrorCode;
import com.knowflow.tenant.context.TenantContext;
import com.knowflow.tenant.context.TenantContextHolder;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;

import java.util.Map;

/**
 * Any handler with a path variable named tenantId must match the validated
 * X-Tenant-Id context. This prevents a caller from using the current workspace's
 * credentials to address another tenant by path.
 */
@Component
public class TenantPathConsistencyInterceptor implements HandlerInterceptor {

    @Override
    public boolean preHandle(
            HttpServletRequest request,
            HttpServletResponse response,
            Object handler
    ) {
        if (!(handler instanceof HandlerMethod)) {
            return true;
        }

        @SuppressWarnings("unchecked")
        Map<String, String> pathVariables = (Map<String, String>) request.getAttribute(
                HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE
        );
        if (pathVariables == null || !pathVariables.containsKey("tenantId")) {
            return true;
        }

        TenantContext context = TenantContextHolder.get();
        if (context == null) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "缺少当前工作空间上下文");
        }

        String pathTenantId = pathVariables.get("tenantId");
        if (!context.tenantId().toString().equals(pathTenantId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "路径租户与当前工作空间不一致");
        }
        return true;
    }
}
