package com.knowflow.common.security;

import com.knowflow.auth.service.TokenHashService;
import com.knowflow.settings.entity.TenantApiKey;
import com.knowflow.settings.enums.ApiKeyScope;
import com.knowflow.settings.mapper.TenantApiKeyMapper;
import com.knowflow.tenant.context.TenantContext;
import com.knowflow.tenant.context.TenantContextHolder;
import com.knowflow.tenant.entity.SysTenant;
import com.knowflow.tenant.entity.SysTenantMember;
import com.knowflow.tenant.enums.MemberStatus;
import com.knowflow.tenant.enums.TenantRole;
import com.knowflow.tenant.enums.TenantStatus;
import com.knowflow.tenant.mapper.SysTenantMapper;
import com.knowflow.tenant.mapper.SysTenantMemberMapper;
import com.knowflow.user.entity.SysUser;
import com.knowflow.user.enums.UserStatus;
import com.knowflow.user.mapper.SysUserMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Authenticates tenant-scoped API keys. API keys are data-plane credentials:
 * they never inherit the creator's OWNER/ADMIN role and are limited to the
 * chat / knowledge-base / document read endpoints.
 */
@Component
@RequiredArgsConstructor
public class ApiKeyAuthenticationFilter extends OncePerRequestFilter {

    private static final String BEARER_PREFIX = "Bearer ";
    private static final String API_KEY_PREFIX = "kf_";
    private static final String TENANT_HEADER = "X-Tenant-Id";

    private final TenantApiKeyMapper apiKeyMapper;
    private final SysTenantMapper tenantMapper;
    private final SysTenantMemberMapper memberMapper;
    private final SysUserMapper userMapper;
    private final TokenHashService tokenHashService;
    private final SecurityResponseWriter responseWriter;

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return true;
        }
        return SecurityPaths.isJwtIgnored(requestPath(request));
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        String token = resolveToken(request);
        if (token == null || !token.startsWith(API_KEY_PREFIX)) {
            filterChain.doFilter(request, response);
            return;
        }

        if (!allowedPath(request)) {
            responseWriter.write(response, HttpStatus.FORBIDDEN,
                    com.knowflow.common.exception.ErrorCode.FORBIDDEN);
            return;
        }

        TenantApiKey key = apiKeyMapper.selectActiveByHash(
                tokenHashService.sha256Hex(token)
        );
        if (key == null) {
            responseWriter.write(response, HttpStatus.UNAUTHORIZED,
                    com.knowflow.common.exception.ErrorCode.UNAUTHORIZED);
            return;
        }

        String header = request.getHeader(TENANT_HEADER);
        if (StringUtils.hasText(header)
                && !header.trim().equals(String.valueOf(key.getTenantId()))) {
            responseWriter.write(response, HttpStatus.FORBIDDEN,
                    com.knowflow.common.exception.ErrorCode.FORBIDDEN);
            return;
        }

        SysTenant tenant = tenantMapper.selectById(key.getTenantId());
        if (tenant == null || tenant.getStatus() != TenantStatus.ACTIVE) {
            responseWriter.write(response, HttpStatus.UNAUTHORIZED,
                    com.knowflow.common.exception.ErrorCode.UNAUTHORIZED);
            return;
        }

        SysUser user = userMapper.selectById(key.getCreatedBy());
        if (user == null || user.getStatus() != UserStatus.ACTIVE) {
            responseWriter.write(response, HttpStatus.UNAUTHORIZED,
                    com.knowflow.common.exception.ErrorCode.UNAUTHORIZED);
            return;
        }

        SysTenantMember membership = memberMapper.selectByTenantAndUser(
                tenant.getId(), user.getId()
        );
        if (membership == null || membership.getStatus() != MemberStatus.ACTIVE) {
            responseWriter.write(response, HttpStatus.UNAUTHORIZED,
                    com.knowflow.common.exception.ErrorCode.UNAUTHORIZED);
            return;
        }

        List<String> scopes = ApiKeyScope.parseStored(key.getScopes());
        if (scopes.isEmpty()) {
            // Invalid stored credential metadata is an authentication failure, not
            // a simple permission denial.
            responseWriter.write(response, HttpStatus.UNAUTHORIZED,
                    com.knowflow.common.exception.ErrorCode.UNAUTHORIZED);
            return;
        }
        if (!scopes.containsAll(requiredScopes(request))) {
            responseWriter.write(response, HttpStatus.FORBIDDEN,
                    com.knowflow.common.exception.ErrorCode.FORBIDDEN);
            return;
        }

        TenantContext context = new TenantContext(
                tenant.getId(),
                tenant.getName(),
                user.getId(),
                TenantRole.MEMBER,
                Set.copyOf(scopes),
                key.getId()
        );
        TenantContextHolder.set(context);

        CustomUserDetails principal = new CustomUserDetails(user, null);
        List<SimpleGrantedAuthority> authorities = new ArrayList<>();
        scopes.forEach(scope -> authorities.add(new SimpleGrantedAuthority(scope)));
        UsernamePasswordAuthenticationToken authentication =
                new UsernamePasswordAuthenticationToken(principal, null, authorities);
        authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
        SecurityContextHolder.getContext().setAuthentication(authentication);

        try {
            apiKeyMapper.touch(key.getId());
            filterChain.doFilter(request, response);
        } finally {
            TenantContextHolder.clear();
        }
    }

    private List<String> requiredScopes(HttpServletRequest request) {
        String path = requestPath(request);
        if ("POST".equalsIgnoreCase(request.getMethod())
                && path.equals("/api/v1/chat/stream")) {
            return List.of(ApiKeyScope.CHAT_USE.code());
        }
        return List.of(ApiKeyScope.KNOWLEDGE_READ.code());
    }

    private boolean allowedPath(HttpServletRequest request) {
        String path = requestPath(request);
        String method = request.getMethod();
        if ("POST".equalsIgnoreCase(method) && path.equals("/api/v1/chat/stream")) {
            return true;
        }
        if (!"GET".equalsIgnoreCase(method)) {
            return false;
        }
        return path.equals("/api/v1/knowledge-bases")
                || path.matches("^/api/v1/knowledge-bases/\\d+$")
                || path.matches("^/api/v1/knowledge-bases/\\d+/documents$")
                || path.matches("^/api/v1/documents/\\d+$")
                || path.matches("^/api/v1/documents/\\d+/status$");
    }

    private String resolveToken(HttpServletRequest request) {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (!StringUtils.hasText(header) || !header.startsWith(BEARER_PREFIX)) {
            return null;
        }
        String token = header.substring(BEARER_PREFIX.length()).trim();
        return token.isEmpty() ? null : token;
    }

    private String requestPath(HttpServletRequest request) {
        String path = request.getRequestURI();
        String contextPath = request.getContextPath();
        if (contextPath != null && !contextPath.isEmpty() && path.startsWith(contextPath)) {
            path = path.substring(contextPath.length());
        }
        return path;
    }
}
