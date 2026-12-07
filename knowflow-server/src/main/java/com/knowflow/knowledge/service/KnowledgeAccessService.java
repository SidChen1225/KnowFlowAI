package com.knowflow.knowledge.service;

import com.knowflow.common.exception.BusinessException;
import com.knowflow.common.exception.ErrorCode;
import com.knowflow.knowledge.entity.KnowledgeBase;
import com.knowflow.knowledge.enums.KnowledgeVisibility;
import com.knowflow.knowledge.mapper.KnowledgeBaseDepartmentMapper;
import com.knowflow.tenant.context.TenantContext;
import com.knowflow.tenant.entity.SysTenant;
import com.knowflow.tenant.entity.SysTenantMember;
import com.knowflow.tenant.enums.MemberStatus;
import com.knowflow.tenant.enums.TenantRole;
import com.knowflow.tenant.enums.TenantStatus;
import com.knowflow.tenant.mapper.SysTenantMapper;
import com.knowflow.tenant.mapper.SysTenantMemberMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@RequiredArgsConstructor
public class KnowledgeAccessService {

    private final SysTenantMemberMapper memberMapper;
    private final SysTenantMapper tenantMapper;
    private final KnowledgeBaseDepartmentMapper departmentMapper;

    public Actor requireActor(TenantContext context) {
        if (context.apiKeyRequest()) {
            // API keys never inherit the creator's OWNER/ADMIN role. They only get
            // ALL-visibility knowledge bases through the MEMBER ACL path.
            SysTenant tenant = tenantMapper.selectById(context.tenantId());
            if (tenant == null || tenant.getStatus() != TenantStatus.ACTIVE) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "企业工作空间不存在或已停用");
            }
            return new Actor(context.userId(), TenantRole.MEMBER, null);
        }
        SysTenantMember member = memberMapper.selectByTenantAndUser(
                context.tenantId(), context.userId()
        );
        if (member == null || member.getStatus() != MemberStatus.ACTIVE) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "当前用户不是有效的企业成员");
        }
        SysTenant tenant = tenantMapper.selectById(context.tenantId());
        if (tenant == null || tenant.getStatus() != TenantStatus.ACTIVE) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "企业工作空间不存在或已停用");
        }
        return new Actor(
                member.getUserId(),
                member.getRole(),
                member.getDepartmentId()
        );
    }

    public boolean canRead(Actor actor, KnowledgeBase knowledgeBase) {
        if (actor.role() == TenantRole.OWNER || actor.role() == TenantRole.ADMIN) {
            return true;
        }
        if (knowledgeBase.getVisibility() == KnowledgeVisibility.ALL) {
            return true;
        }
        if (knowledgeBase.getVisibility() == KnowledgeVisibility.ADMIN) {
            return false;
        }
        return actor.departmentId() != null
                && departmentMapper.exists(
                        knowledgeBase.getId(),
                        actor.departmentId(),
                        knowledgeBase.getTenantId()
                );
    }

    public KnowledgeBase requireReadable(
            Actor actor,
            KnowledgeBase knowledgeBase
    ) {
        if (knowledgeBase == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "知识库不存在");
        }
        if (!canRead(actor, knowledgeBase)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "无权访问该知识库");
        }
        return knowledgeBase;
    }

    public KnowledgeBase requireManageable(
            Actor actor,
            KnowledgeBase knowledgeBase
    ) {
        requireReadable(actor, knowledgeBase);
        if (!actor.role().hasPermission(
                com.knowflow.tenant.enums.TenantPermission.KNOWLEDGE_MANAGE
        )) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "无权管理该知识库");
        }
        return knowledgeBase;
    }

    public void requireAdmin(Actor actor) {
        if (actor.role() != TenantRole.OWNER && actor.role() != TenantRole.ADMIN) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "仅 OWNER/ADMIN 可执行该操作");
        }
    }

    public List<KnowledgeBase> filterReadable(
            Actor actor,
            List<KnowledgeBase> knowledgeBases
    ) {
        return knowledgeBases.stream()
                .filter(knowledgeBase -> canRead(actor, knowledgeBase))
                .toList();
    }

    public record Actor(Long userId, TenantRole role, Long departmentId) {
    }
}
