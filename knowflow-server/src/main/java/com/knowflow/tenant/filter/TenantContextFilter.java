package com.knowflow.tenant.filter;

import com.knowflow.common.exception.ErrorCode;
import com.knowflow.common.security.CustomUserDetails;
import com.knowflow.common.security.SecurityPaths;
import com.knowflow.common.security.SecurityResponseWriter;
import com.knowflow.tenant.context.TenantContext;
import com.knowflow.tenant.context.TenantContextHolder;
import com.knowflow.tenant.entity.SysTenant;
import com.knowflow.tenant.entity.SysTenantMember;
import com.knowflow.tenant.enums.MemberStatus;
import com.knowflow.tenant.enums.TenantRole;
import com.knowflow.tenant.enums.TenantStatus;
import com.knowflow.tenant.mapper.SysTenantMapper;
import com.knowflow.tenant.mapper.SysTenantMemberMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Resolves the optional X-Tenant-Id header into a validated TenantContext and adds
 * tenant role/permission authorities for method security.
 *
 * <p>The header is only a candidate. Membership and tenant status are always
 * re-read from the database; a header by itself never grants access.</p>
 */
@Component
@RequiredArgsConstructor
public class TenantContextFilter extends OncePerRequestFilter {

    public static final String TENANT_HEADER = "X-Tenant-Id";

    private final SysTenantMemberMapper memberMapper;
    private final SysTenantMapper tenantMapper;
    private final SecurityResponseWriter responseWriter;

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return true;
        }
        return SecurityPaths.isTenantContextIgnored(requestPath(request));
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        TenantContextHolder.clear();
        try {
            String header = request.getHeader(TENANT_HEADER);
            if (!StringUtils.hasText(header)) {
                filterChain.doFilter(request, response);
                return;
            }

            Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
            if (authentication == null
                    || !(authentication.getPrincipal() instanceof CustomUserDetails principal)
                    || principal.getUserId() == null) {
                // Let the authorization filter produce the real 401.
                filterChain.doFilter(request, response);
                return;
            }

            Long tenantId;
            try {
                tenantId = Long.valueOf(header.trim());
                if (tenantId <= 0) {
                    throw new NumberFormatException("non-positive tenant");
                }
            } catch (NumberFormatException ex) {
                deny(response);
                return;
            }

            SysTenantMember member = memberMapper.selectByTenantAndUser(
                    tenantId, principal.getUserId()
            );
            if (member == null || member.getStatus() != MemberStatus.ACTIVE) {
                deny(response);
                return;
            }

            SysTenant tenant = tenantMapper.selectById(tenantId);
            if (tenant == null || tenant.getStatus() != TenantStatus.ACTIVE) {
                deny(response);
                return;
            }

            TenantRole role = member.getRole();
            Set<String> permissions = role.getPermissions().stream()
                    .map(permission -> permission.getCode())
                    .collect(Collectors.toUnmodifiableSet());

            TenantContext context = new TenantContext(
                    tenant.getId(),
                    tenant.getName(),
                    principal.getUserId(),
                    role,
                    permissions,
                    null
            );
            TenantContextHolder.set(context);

            List<GrantedAuthority> authorities = new ArrayList<>();
            authorities.add(new SimpleGrantedAuthority("ROLE_" + role.name()));
            permissions.forEach(permission ->
                    authorities.add(new SimpleGrantedAuthority(permission)));

            UsernamePasswordAuthenticationToken authenticated =
                    new UsernamePasswordAuthenticationToken(
                            principal,
                            null,
                            authorities
                    );
            authenticated.setDetails(authentication.getDetails());
            SecurityContextHolder.getContext().setAuthentication(authenticated);

            filterChain.doFilter(request, response);
        } finally {
            TenantContextHolder.clear();
        }
    }

    private void deny(HttpServletResponse response) throws IOException {
        TenantContextHolder.clear();
        responseWriter.write(response, HttpStatus.FORBIDDEN, ErrorCode.FORBIDDEN);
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
