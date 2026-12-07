package com.knowflow.tenant.service;

import com.knowflow.auth.vo.WorkspaceVO;
import com.knowflow.common.exception.BusinessException;
import com.knowflow.common.exception.ErrorCode;
import com.knowflow.tenant.context.TenantContext;
import com.knowflow.tenant.context.TenantContextHolder;
import com.knowflow.tenant.dto.TenantCreateRequest;
import com.knowflow.tenant.dto.TenantUpdateRequest;
import com.knowflow.tenant.entity.SysTenant;
import com.knowflow.tenant.entity.SysTenantMember;
import com.knowflow.tenant.enums.MemberStatus;
import com.knowflow.tenant.enums.TenantPlan;
import com.knowflow.tenant.enums.TenantRole;
import com.knowflow.tenant.enums.TenantStatus;
import com.knowflow.tenant.mapper.SysTenantMapper;
import com.knowflow.tenant.mapper.SysTenantMemberMapper;
import com.knowflow.tenant.mapper.WorkspaceMembershipRow;
import com.knowflow.tenant.vo.TenantDetailVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class TenantService {

    private final SysTenantMapper tenantMapper;
    private final SysTenantMemberMapper memberMapper;
    private final Clock clock;

    @Transactional(rollbackFor = Exception.class)
    public TenantDetailVO create(Long userId, TenantCreateRequest request) {
        String name = request.name().trim();
        String industry = trimToNull(request.industry());

        SysTenant tenant = new SysTenant();
        tenant.setName(name);
        tenant.setSlug(generateSlug());
        tenant.setIndustry(industry);
        tenant.setPlan(TenantPlan.TEAM);
        tenant.setStatus(TenantStatus.ACTIVE);
        tenant.setOwnerUserId(userId);
        tenantMapper.insert(tenant);

        SysTenantMember member = new SysTenantMember();
        member.setTenantId(tenant.getId());
        member.setUserId(userId);
        member.setRole(TenantRole.OWNER);
        member.setStatus(MemberStatus.ACTIVE);
        member.setJoinedAt(OffsetDateTime.now(clock));
        memberMapper.insert(member);

        return toDetail(tenant, member.getRole(), permissions(member.getRole()));
    }

    public List<WorkspaceVO> list(Long userId) {
        return memberMapper.selectWorkspacesByUserId(userId).stream()
                .map(this::toWorkspace)
                .toList();
    }

    public TenantDetailVO current() {
        TenantContext context = TenantContextHolder.require();
        SysTenant tenant = requireActiveTenant(context.tenantId());
        return toDetail(tenant, context.role(), List.copyOf(context.permissions()));
    }

    public TenantDetailVO get(Long userId, Long tenantId) {
        MembershipTenant membership = requireMembership(userId, tenantId);
        return toDetail(
                membership.tenant(),
                membership.member().getRole(),
                permissions(membership.member().getRole())
        );
    }

    @Transactional(rollbackFor = Exception.class)
    public TenantDetailVO update(Long userId, Long tenantId, TenantUpdateRequest request) {
        MembershipTenant membership = requireMembership(userId, tenantId);
        TenantRole role = membership.member().getRole();
        if (role != TenantRole.OWNER && role != TenantRole.ADMIN) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "无权修改该工作空间");
        }

        SysTenant tenant = membership.tenant();
        tenant.setName(request.name().trim());
        tenantMapper.updateById(tenant);
        return toDetail(tenant, role, permissions(role));
    }

    public WorkspaceVO switchWorkspace(Long userId, Long tenantId) {
        MembershipTenant membership = requireMembership(userId, tenantId);
        return toWorkspace(membership.tenant(), membership.member().getRole());
    }

    private MembershipTenant requireMembership(Long userId, Long tenantId) {
        SysTenantMember member = memberMapper.selectByTenantAndUser(tenantId, userId);
        if (member == null || member.getStatus() != MemberStatus.ACTIVE) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "无权访问该工作空间");
        }
        SysTenant tenant = requireActiveTenant(tenantId);
        return new MembershipTenant(tenant, member);
    }

    private SysTenant requireActiveTenant(Long tenantId) {
        SysTenant tenant = tenantMapper.selectById(tenantId);
        if (tenant == null || tenant.getStatus() != TenantStatus.ACTIVE) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "企业工作空间不存在或已停用");
        }
        return tenant;
    }

    private TenantDetailVO toDetail(
            SysTenant tenant,
            TenantRole role,
            List<String> permissions
    ) {
        return new TenantDetailVO(
                tenant.getId(),
                tenant.getName(),
                tenant.getSlug(),
                tenant.getIndustry(),
                tenant.getPlan(),
                tenant.getStatus(),
                role,
                permissions,
                tenant.getOwnerUserId()
        );
    }

    private WorkspaceVO toWorkspace(WorkspaceMembershipRow row) {
        return new WorkspaceVO(
                row.getTenantId(),
                row.getTenantName(),
                row.getSlug(),
                row.getPlan(),
                row.getRole(),
                permissions(row.getRole())
        );
    }

    private WorkspaceVO toWorkspace(SysTenant tenant, TenantRole role) {
        return new WorkspaceVO(
                tenant.getId(),
                tenant.getName(),
                tenant.getSlug(),
                tenant.getPlan(),
                role,
                permissions(role)
        );
    }

    private List<String> permissions(TenantRole role) {
        return role.getPermissions().stream()
                .map(permission -> permission.getCode())
                .toList();
    }

    private String trimToNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }

    private String generateSlug() {
        return "ws-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    }

    private record MembershipTenant(SysTenant tenant, SysTenantMember member) {
    }
}
