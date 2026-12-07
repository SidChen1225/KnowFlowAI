package com.knowflow.member.service;

import com.knowflow.auth.mapper.SysRefreshTokenMapper;
import com.knowflow.common.exception.BusinessException;
import com.knowflow.common.exception.ErrorCode;
import com.knowflow.member.dto.UpdateMemberDepartmentRequest;
import com.knowflow.member.dto.UpdateMemberRoleRequest;
import com.knowflow.member.dto.UpdateMemberStatusRequest;
import com.knowflow.member.vo.MemberVO;
import com.knowflow.settings.mapper.TenantApiKeyMapper;
import com.knowflow.tenant.context.TenantContext;
import com.knowflow.tenant.context.TenantContextHolder;
import com.knowflow.tenant.entity.SysDepartment;
import com.knowflow.tenant.entity.SysTenant;
import com.knowflow.tenant.entity.SysTenantMember;
import com.knowflow.tenant.enums.DepartmentStatus;
import com.knowflow.tenant.enums.MemberStatus;
import com.knowflow.tenant.enums.TenantRole;
import com.knowflow.tenant.enums.TenantStatus;
import com.knowflow.tenant.mapper.MemberRow;
import com.knowflow.tenant.mapper.SysDepartmentMapper;
import com.knowflow.tenant.mapper.SysTenantMemberMapper;
import com.knowflow.tenant.mapper.SysTenantMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
public class MemberService {

    private final SysTenantMemberMapper memberMapper;
    private final SysTenantMapper tenantMapper;
    private final SysRefreshTokenMapper refreshTokenMapper;
    private final TenantApiKeyMapper apiKeyMapper;
    private final SysDepartmentMapper departmentMapper;

    @PreAuthorize("hasAuthority('member:read')")
    public List<MemberVO> list() {
        TenantContext context = TenantContextHolder.require();
        requireActor(context);
        return memberMapper.selectMembersByTenantId(context.tenantId()).stream()
                .map(this::toMember)
                .toList();
    }

    @PreAuthorize("hasAuthority('member:role')")
    @Transactional(rollbackFor = Exception.class)
    public MemberVO updateRole(Long memberId, UpdateMemberRoleRequest request) {
        TenantContext context = TenantContextHolder.require();
        SysTenantMember actor = requireActor(context);
        SysTenantMember target = requireTarget(context.tenantId(), memberId);

        rejectSelf(context, target, "不能修改自己的角色");
        if (!actor.getRole().canManage(target.getRole())
                || !actor.getRole().canManage(request.role())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "无权管理该成员或目标角色");
        }

        if (target.getRole() == TenantRole.OWNER
                && request.role() != TenantRole.OWNER) {
            ensureNotLastOwner(context.tenantId());
        }

        int updated = memberMapper.updateRole(memberId, context.tenantId(), request.role());
        if (updated == 0) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "成员不存在");
        }

        MemberRow row = memberMapper.selectMemberByIdAndTenant(memberId, context.tenantId());
        if (row == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "成员不存在");
        }
        return toMember(row);
    }

    @PreAuthorize("hasAuthority('member:status')")
    @Transactional(rollbackFor = Exception.class)
    public MemberVO updateStatus(Long memberId, UpdateMemberStatusRequest request) {
        TenantContext context = TenantContextHolder.require();
        SysTenantMember actor = requireActor(context);
        SysTenantMember target = requireTarget(context.tenantId(), memberId);

        rejectSelf(context, target, "不能启停自己的成员状态");
        if (!actor.getRole().canManage(target.getRole())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "无权启停该成员");
        }
        if (target.getStatus() == request.status()) {
            return toMember(requireRow(context.tenantId(), memberId));
        }
        if (target.getRole() == TenantRole.OWNER
                && request.status() == MemberStatus.DISABLED) {
            ensureNotLastOwner(context.tenantId());
        }

        int updated = memberMapper.updateStatus(
                memberId, context.tenantId(), request.status()
        );
        if (updated == 0) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "成员不存在");
        }
        if (request.status() == MemberStatus.DISABLED) {
            // Strict strategy: revoke every refresh session for this user. The JWT
            // filter's active-family check then invalidates existing access tokens.
            refreshTokenMapper.revokeAllForUser(target.getUserId(), "MEMBER_DISABLED");
            // API keys are tenant-scoped, so only revoke keys created by this user
            // inside the current tenant. Other tenants keep their own keys.
            apiKeyMapper.revokeActiveByTenantAndCreator(
                    context.tenantId(), target.getUserId()
            );
        }
        return toMember(requireRow(context.tenantId(), memberId));
    }

    @PreAuthorize("hasAuthority('member:department')")
    @Transactional(rollbackFor = Exception.class)
    public MemberVO updateDepartment(
            Long memberId,
            UpdateMemberDepartmentRequest request
    ) {
        TenantContext context = TenantContextHolder.require();
        SysTenantMember actor = requireActor(context);
        SysTenantMember target = requireTarget(context.tenantId(), memberId);
        if (!actor.getRole().canManage(target.getRole())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "无权调整该成员部门");
        }

        Long departmentId = request.departmentId();
        if (departmentId != null) {
            SysDepartment department = departmentMapper.selectById(departmentId);
            if (department == null
                    || !context.tenantId().equals(department.getTenantId())
                    || department.getStatus() != DepartmentStatus.ACTIVE) {
                throw new BusinessException(
                        ErrorCode.BAD_REQUEST, "部门不存在或不可用"
                );
            }
        }
        int updated = memberMapper.updateDepartment(
                memberId, context.tenantId(), departmentId
        );
        if (updated == 0) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "成员不存在");
        }
        return toMember(requireRow(context.tenantId(), memberId));
    }

    @PreAuthorize("hasAuthority('member:remove')")
    @Transactional(rollbackFor = Exception.class)
    public void remove(Long memberId) {
        TenantContext context = TenantContextHolder.require();
        SysTenantMember actor = requireActor(context);
        SysTenantMember target = requireTarget(context.tenantId(), memberId);

        rejectSelf(context, target, "不能移除自己");
        if (!actor.getRole().canManage(target.getRole())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "无权移除该成员");
        }

        if (target.getRole() == TenantRole.OWNER) {
            ensureNotLastOwner(context.tenantId());
        }

        // Revoke data-plane credentials before deleting the membership. Both writes
        // are in this transaction, so a delete failure also rolls the key changes back.
        apiKeyMapper.revokeActiveByTenantAndCreator(
                context.tenantId(), target.getUserId()
        );

        int deleted = memberMapper.deleteByIdAndTenant(memberId, context.tenantId());
        if (deleted == 0) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "成员不存在");
        }
        // Refresh tokens are intentionally not revoked here: the table has no
        // tenant_id, and a global revoke would terminate the user's sessions in
        // other tenants. TenantContextFilter re-checks membership on every JWT
        // request, so the removed tenant remains inaccessible.
    }

    private SysTenantMember requireActor(TenantContext context) {
        SysTenantMember actor = memberMapper.selectByTenantAndUser(
                context.tenantId(), context.userId()
        );
        if (actor == null || actor.getStatus() != MemberStatus.ACTIVE) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "当前用户不是有效的企业成员");
        }
        SysTenant tenant = tenantMapper.selectById(context.tenantId());
        if (tenant == null || tenant.getStatus() != TenantStatus.ACTIVE) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "企业工作空间不存在或已停用");
        }
        return actor;
    }

    private MemberRow requireRow(Long tenantId, Long memberId) {
        MemberRow row = memberMapper.selectMemberByIdAndTenant(memberId, tenantId);
        if (row == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "成员不存在");
        }
        return row;
    }

    private SysTenantMember requireTarget(Long tenantId, Long memberId) {
        SysTenantMember target = memberMapper.selectByIdAndTenant(memberId, tenantId);
        if (target == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "成员不存在");
        }
        return target;
    }

    private void rejectSelf(TenantContext context, SysTenantMember target, String message) {
        if (context.userId().equals(target.getUserId())) {
            throw new BusinessException(ErrorCode.CONFLICT, message);
        }
    }

    /**
     * Tenant row lock serializes owner-count changes. The same transaction then
     * counts active OWNERs after the lock, preventing two concurrent demotions from
     * both observing an owner count above one.
     */
    private void ensureNotLastOwner(Long tenantId) {
        tenantMapper.selectByIdForUpdate(tenantId);
        if (memberMapper.countActiveOwners(tenantId) <= 1) {
            throw new BusinessException(
                    ErrorCode.CONFLICT,
                    "不能移除或降级最后一个 OWNER"
            );
        }
    }

    private MemberVO toMember(MemberRow row) {
        return new MemberVO(
                row.getId(),
                row.getUserId(),
                row.getUsername(),
                row.getEmail(),
                row.getDisplayName(),
                row.getRole(),
                row.getStatus(),
                row.getDepartmentId(),
                row.getJoinedAt()
        );
    }
}
