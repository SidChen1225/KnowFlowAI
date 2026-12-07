package com.knowflow.application.service;

import com.knowflow.application.dto.ApplicationRequest;
import com.knowflow.application.entity.AiApplication;
import com.knowflow.application.entity.AiApplicationKb;
import com.knowflow.application.enums.ApplicationType;
import com.knowflow.application.mapper.AiApplicationKbMapper;
import com.knowflow.application.mapper.AiApplicationMapper;
import com.knowflow.application.vo.ApplicationVO;
import com.knowflow.common.exception.BusinessException;
import com.knowflow.common.exception.ErrorCode;
import com.knowflow.knowledge.entity.KnowledgeBase;
import com.knowflow.knowledge.mapper.KnowledgeBaseMapper;
import com.knowflow.knowledge.service.KnowledgeAccessService;
import com.knowflow.tenant.context.TenantContext;
import com.knowflow.tenant.context.TenantContextHolder;
import com.knowflow.tenant.enums.TenantPermission;
import com.knowflow.tenant.enums.TenantRole;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class ApplicationService {

    private final AiApplicationMapper applicationMapper;
    private final AiApplicationKbMapper applicationKbMapper;
    private final KnowledgeBaseMapper knowledgeBaseMapper;
    private final KnowledgeAccessService accessService;

    @PreAuthorize("hasAuthority('chat:use')")
    public List<ApplicationVO> list() {
        TenantContext context = TenantContextHolder.require();
        KnowledgeAccessService.Actor actor = accessService.requireActor(context);
        boolean manager = actor.role().hasPermission(TenantPermission.APPLICATION_MANAGE);
        return applicationMapper.selectByTenant(context.tenantId()).stream()
                .filter(app -> manager || Boolean.TRUE.equals(app.getPublished()))
                .map(this::toVO)
                .toList();
    }

    @PreAuthorize("hasAuthority('chat:use')")
    public ApplicationVO get(Long id) {
        TenantContext context = TenantContextHolder.require();
        KnowledgeAccessService.Actor actor = accessService.requireActor(context);
        AiApplication app = requireApplication(context.tenantId(), id);
        requireViewable(actor, app);
        return toVO(app);
    }

    @PreAuthorize("hasAuthority('application:manage')")
    @Transactional(rollbackFor = Exception.class)
    public ApplicationVO create(ApplicationRequest request) {
        TenantContext context = TenantContextHolder.require();
        KnowledgeAccessService.Actor actor = accessService.requireActor(context);
        String name = request.name().trim();
        if (applicationMapper.selectByTenantAndName(context.tenantId(), name) != null) {
            throw new BusinessException(ErrorCode.CONFLICT, "应用名称已存在");
        }
        List<Long> kbIds = validateKnowledgeBases(
                context.tenantId(), actor, request.knowledgeBaseIds()
        );

        AiApplication app = new AiApplication();
        app.setTenantId(context.tenantId());
        app.setName(name);
        app.setType(request.type() == null ? ApplicationType.KNOWLEDGE_QA : request.type());
        app.setDescription(trimToNull(request.description()));
        app.setSystemPrompt(trimToNull(request.systemPrompt()));
        app.setLlmModel(trimToNull(request.llmModel()));
        app.setRerankModel(trimToNull(request.rerankModel()));
        app.setPublished(false);
        app.setCreatedBy(actor.userId());
        try {
            applicationMapper.insert(app);
        } catch (DuplicateKeyException ex) {
            throw new BusinessException(ErrorCode.CONFLICT, "应用名称已存在", ex);
        }
        insertBindings(context.tenantId(), app.getId(), kbIds);
        return toVO(app);
    }

    @PreAuthorize("hasAuthority('application:manage')")
    @Transactional(rollbackFor = Exception.class)
    public ApplicationVO update(Long id, ApplicationRequest request) {
        TenantContext context = TenantContextHolder.require();
        KnowledgeAccessService.Actor actor = accessService.requireActor(context);
        AiApplication app = requireApplication(context.tenantId(), id);
        String name = request.name().trim();
        AiApplication sameName = applicationMapper.selectByTenantAndName(
                context.tenantId(), name
        );
        if (sameName != null && !sameName.getId().equals(id)) {
            throw new BusinessException(ErrorCode.CONFLICT, "应用名称已存在");
        }
        List<Long> kbIds = validateKnowledgeBases(
                context.tenantId(), actor, request.knowledgeBaseIds()
        );

        app.setName(name);
        app.setType(request.type() == null ? app.getType() : request.type());
        app.setDescription(trimToNull(request.description()));
        app.setSystemPrompt(trimToNull(request.systemPrompt()));
        app.setLlmModel(trimToNull(request.llmModel()));
        app.setRerankModel(trimToNull(request.rerankModel()));
        applicationMapper.updateById(app);
        applicationKbMapper.deleteByApplication(id, context.tenantId());
        insertBindings(context.tenantId(), id, kbIds);
        return toVO(app);
    }

    @PreAuthorize("hasAuthority('application:manage')")
    @Transactional(rollbackFor = Exception.class)
    public ApplicationVO togglePublish(Long id) {
        TenantContext context = TenantContextHolder.require();
        KnowledgeAccessService.Actor actor = accessService.requireActor(context);
        AiApplication app = requireApplication(context.tenantId(), id);
        boolean next = !Boolean.TRUE.equals(app.getPublished());
        if (next && applicationKbMapper.selectKnowledgeBaseIds(id, context.tenantId()).isEmpty()) {
            throw new BusinessException(ErrorCode.CONFLICT, "发布前至少绑定一个知识库");
        }
        app.setPublished(next);
        applicationMapper.updateById(app);
        return toVO(app);
    }

    @PreAuthorize("hasAnyAuthority('ROLE_OWNER','ROLE_ADMIN')")
    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id) {
        TenantContext context = TenantContextHolder.require();
        KnowledgeAccessService.Actor actor = accessService.requireActor(context);
        accessService.requireAdmin(actor);
        AiApplication app = requireApplication(context.tenantId(), id);
        applicationMapper.deleteById(app.getId());
    }

    public AiApplication forChat(Long tenantId, KnowledgeAccessService.Actor actor, Long id) {
        AiApplication app = requireApplication(tenantId, id);
        requireViewable(actor, app);
        return app;
    }

    public List<ApplicationVO> published() {
        TenantContext context = TenantContextHolder.require();
        return applicationMapper.selectByTenant(context.tenantId()).stream()
                .filter(app -> Boolean.TRUE.equals(app.getPublished()))
                .map(this::toVO)
                .toList();
    }

    private AiApplication requireApplication(Long tenantId, Long id) {
        AiApplication app = applicationMapper.selectByIdAndTenant(id, tenantId);
        if (app == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "应用不存在");
        }
        return app;
    }

    private void requireViewable(KnowledgeAccessService.Actor actor, AiApplication app) {
        if (!Boolean.TRUE.equals(app.getPublished())
                && !actor.role().hasPermission(TenantPermission.APPLICATION_MANAGE)) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "应用不存在");
        }
    }

    private List<Long> validateKnowledgeBases(
            Long tenantId,
            KnowledgeAccessService.Actor actor,
            List<Long> ids
    ) {
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        Set<Long> unique = new HashSet<>(ids);
        List<Long> result = new ArrayList<>();
        for (Long id : unique) {
            KnowledgeBase kb = knowledgeBaseMapper.selectByIdAndTenant(id, tenantId);
            if (kb == null) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "知识库不存在");
            }
            accessService.requireReadable(actor, kb);
            result.add(id);
        }
        return result;
    }

    private void insertBindings(Long tenantId, Long applicationId, List<Long> kbIds) {
        for (Long kbId : kbIds) {
            AiApplicationKb relation = new AiApplicationKb();
            relation.setTenantId(tenantId);
            relation.setApplicationId(applicationId);
            relation.setKnowledgeBaseId(kbId);
            applicationKbMapper.insert(relation);
        }
    }

    private ApplicationVO toVO(AiApplication app) {
        List<Long> ids = applicationKbMapper.selectKnowledgeBaseIds(
                app.getId(), app.getTenantId()
        );
        List<String> names = ids.stream()
                .map(id -> knowledgeBaseMapper.selectByIdAndTenant(id, app.getTenantId()))
                .filter(kb -> kb != null)
                .map(KnowledgeBase::getName)
                .toList();
        return new ApplicationVO(
                app.getId(),
                app.getName(),
                app.getType(),
                app.getDescription(),
                app.getSystemPrompt(),
                app.getLlmModel(),
                app.getRerankModel(),
                Boolean.TRUE.equals(app.getPublished()),
                ids,
                names,
                app.getCreatedBy(),
                app.getCreatedAt(),
                app.getUpdatedAt()
        );
    }

    private String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
