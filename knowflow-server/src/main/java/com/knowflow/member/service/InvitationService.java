package com.knowflow.member.service;

import com.knowflow.auth.service.TokenHashService;
import com.knowflow.common.config.KnowFlowProperties;
import com.knowflow.common.exception.BusinessException;
import com.knowflow.common.exception.ErrorCode;
import com.knowflow.member.dto.InvitationCreateRequest;
import com.knowflow.member.entity.SysTenantInvitation;
import com.knowflow.member.enums.InvitationStatus;
import com.knowflow.member.mapper.SysTenantInvitationMapper;
import com.knowflow.member.vo.InvitationVO;
import com.knowflow.member.vo.MemberVO;
import com.knowflow.tenant.context.TenantContext;
import com.knowflow.tenant.context.TenantContextHolder;
import com.knowflow.tenant.entity.SysTenant;
import com.knowflow.tenant.entity.SysTenantMember;
import com.knowflow.tenant.enums.MemberStatus;
import com.knowflow.tenant.enums.TenantStatus;
import com.knowflow.tenant.mapper.MemberRow;
import com.knowflow.tenant.mapper.SysTenantMapper;
import com.knowflow.tenant.mapper.SysTenantMemberMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;

@Service
@RequiredArgsConstructor
public class InvitationService {

    private final SysTenantInvitationMapper invitationMapper;
    private final SysTenantMemberMapper memberMapper;
    private final SysTenantMapper tenantMapper;
    private final TokenHashService tokenHashService;
    private final KnowFlowProperties properties;
    private final Clock clock;

    @PreAuthorize("hasAuthority('member:invite')")
    @Transactional(rollbackFor = Exception.class)
    public InvitationVO create(InvitationCreateRequest request) {
        TenantContext context = TenantContextHolder.require();
        SysTenantMember actor = requireActor(context);
        if (!actor.getRole().canInvite(request.role())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "无权邀请该角色");
        }

        String email = normalizeEmail(request.email());
        OffsetDateTime now = OffsetDateTime.now(clock);
        SysTenantInvitation existing = invitationMapper.selectPendingByTenantAndEmail(
                context.tenantId(), email
        );
        if (existing != null) {
            if (existing.getExpiresAt().isAfter(now)) {
                throw new BusinessException(ErrorCode.CONFLICT, "该邮箱已有待接受的邀请");
            }
            existing.setStatus(InvitationStatus.EXPIRED);
            invitationMapper.updateById(existing);
        }

        String rawToken = tokenHashService.generateOpaqueToken();
        SysTenantInvitation invitation = new SysTenantInvitation();
        invitation.setTenantId(context.tenantId());
        invitation.setEmail(email);
        invitation.setRole(request.role());
        invitation.setTokenHash(tokenHashService.sha256Hex(rawToken));
        invitation.setInvitedBy(context.userId());
        invitation.setStatus(InvitationStatus.PENDING);
        invitation.setExpiresAt(now.plus(properties.getInvitation().getTtl()));

        try {
            invitationMapper.insert(invitation);
        } catch (DuplicateKeyException ex) {
            throw new BusinessException(ErrorCode.CONFLICT, "该邮箱已有待接受的邀请", ex);
        }

        String exposedToken = properties.getInvitation().isExposeToken() ? rawToken : null;
        return toVO(invitation, exposedToken);
    }

    @PreAuthorize("hasAuthority('member:invite')")
    public List<InvitationVO> list() {
        TenantContext context = TenantContextHolder.require();
        requireActor(context);
        return invitationMapper.selectByTenantId(context.tenantId()).stream()
                .map(invitation -> toVO(invitation, null))
                .toList();
    }

    @PreAuthorize("hasAuthority('member:invite')")
    @Transactional(rollbackFor = Exception.class)
    public void cancel(Long invitationId) {
        TenantContext context = TenantContextHolder.require();
        requireActor(context);

        SysTenantInvitation invitation = invitationMapper.selectByIdAndTenant(
                invitationId, context.tenantId()
        );
        if (invitation == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "邀请不存在");
        }
        if (invitation.getStatus() != InvitationStatus.PENDING) {
            throw new BusinessException(ErrorCode.CONFLICT, "邀请已处理，不能取消");
        }
        invitation.setStatus(InvitationStatus.REVOKED);
        invitationMapper.updateById(invitation);
    }

    @PreAuthorize("isAuthenticated()")
    @Transactional(rollbackFor = Exception.class)
    public MemberVO accept(Long userId, String userEmail, String rawToken) {
        String hash = tokenHashService.sha256Hex(rawToken);
        SysTenantInvitation invitation = invitationMapper.selectByTokenHashForUpdate(hash);
        if (invitation == null) {
            throw new BusinessException(ErrorCode.UNPROCESSABLE_ENTITY, "邀请不存在或已失效");
        }
        if (invitation.getStatus() != InvitationStatus.PENDING) {
            throw new BusinessException(ErrorCode.CONFLICT, "邀请已被使用或撤销");
        }

        OffsetDateTime now = OffsetDateTime.now(clock);
        if (!invitation.getExpiresAt().isAfter(now)) {
            invitation.setStatus(InvitationStatus.EXPIRED);
            invitationMapper.updateById(invitation);
            throw new BusinessException(ErrorCode.UNPROCESSABLE_ENTITY, "邀请已过期");
        }

        if (!invitation.getEmail().equalsIgnoreCase(normalizeEmail(userEmail))) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "邀请邮箱与当前账号不一致");
        }

        SysTenant tenant = tenantMapper.selectById(invitation.getTenantId());
        if (tenant == null || tenant.getStatus() != TenantStatus.ACTIVE) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "企业工作空间不存在或已停用");
        }

        SysTenantMember existing = memberMapper.selectByTenantAndUser(
                invitation.getTenantId(), userId
        );
        if (existing != null) {
            throw new BusinessException(ErrorCode.CONFLICT, "你已经是该企业成员");
        }

        SysTenantMember member = new SysTenantMember();
        member.setTenantId(invitation.getTenantId());
        member.setUserId(userId);
        member.setRole(invitation.getRole());
        member.setStatus(MemberStatus.ACTIVE);
        member.setInvitedBy(invitation.getInvitedBy());
        member.setJoinedAt(now);
        try {
            memberMapper.insert(member);
        } catch (DuplicateKeyException ex) {
            throw new BusinessException(ErrorCode.CONFLICT, "你已经是该企业成员", ex);
        }

        invitation.setStatus(InvitationStatus.ACCEPTED);
        invitation.setAcceptedAt(now);
        invitation.setAcceptedBy(userId);
        invitationMapper.updateById(invitation);

        MemberRow row = memberMapper.selectMemberByIdAndTenant(
                member.getId(), invitation.getTenantId()
        );
        return toMember(row);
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

    private InvitationVO toVO(SysTenantInvitation invitation, String token) {
        return new InvitationVO(
                invitation.getId(),
                invitation.getEmail(),
                invitation.getRole(),
                invitation.getStatus(),
                invitation.getExpiresAt(),
                invitation.getInvitedBy(),
                invitation.getCreatedAt(),
                token
        );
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

    private String normalizeEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }
}
