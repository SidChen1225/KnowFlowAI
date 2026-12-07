package com.knowflow.knowledge.service;

import com.knowflow.common.config.KnowFlowProperties;
import com.knowflow.common.exception.BusinessException;
import com.knowflow.common.exception.ErrorCode;
import com.knowflow.common.response.PageResponse;
import com.knowflow.document.entity.Document;
import com.knowflow.document.entity.DocumentTask;
import com.knowflow.document.enums.DocumentStage;
import com.knowflow.document.enums.DocumentStatus;
import com.knowflow.document.enums.DocumentTaskStatus;
import com.knowflow.document.enums.DocumentTaskType;
import com.knowflow.document.mapper.DocumentChunkMapper;
import com.knowflow.document.mapper.DocumentMapper;
import com.knowflow.document.mapper.DocumentTaskMapper;
import com.knowflow.embedding.EmbeddingProvider;
import com.knowflow.embedding.migration.EmbeddingReindexJobMapper;
import com.knowflow.knowledge.dto.KnowledgeBaseCreateRequest;
import com.knowflow.knowledge.dto.KnowledgeBaseUpdateRequest;
import com.knowflow.knowledge.entity.KnowledgeBase;
import com.knowflow.knowledge.entity.KnowledgeBaseDepartment;
import com.knowflow.knowledge.enums.KnowledgeBaseStatus;
import com.knowflow.knowledge.enums.KnowledgeVisibility;
import com.knowflow.knowledge.mapper.KnowledgeBaseDepartmentMapper;
import com.knowflow.knowledge.mapper.KnowledgeBaseMapper;
import com.knowflow.knowledge.vo.EmbeddingModelVO;
import com.knowflow.knowledge.vo.KnowledgeBaseVO;
import com.knowflow.storage.StorageService;
import com.knowflow.tenant.context.TenantContext;
import com.knowflow.tenant.context.TenantContextHolder;
import com.knowflow.tenant.entity.SysDepartment;
import com.knowflow.tenant.enums.DepartmentStatus;
import com.knowflow.tenant.mapper.SysDepartmentMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class KnowledgeBaseService {

    private final KnowledgeBaseMapper knowledgeBaseMapper;
    private final KnowledgeBaseDepartmentMapper departmentMapper;
    private final SysDepartmentMapper sysDepartmentMapper;
    private final DocumentMapper documentMapper;
    private final DocumentChunkMapper chunkMapper;
    private final DocumentTaskMapper taskMapper;
    private final KnowledgeAccessService accessService;
    private final EmbeddingProvider embeddingProvider;
    private final EmbeddingReindexJobMapper reindexJobMapper;
    private final StorageService storageService;
    private final KnowFlowProperties properties;

    @PreAuthorize("hasAuthority('knowledge:read')")
    public PageResponse<KnowledgeBaseVO> list(
            int page,
            int size,
            String keyword,
            String sort
    ) {
        TenantContext context = TenantContextHolder.require();
        KnowledgeAccessService.Actor actor = accessService.requireActor(context);

        int safePage = Math.max(1, page);
        int safeSize = Math.min(100, Math.max(1, size));
        String query = keyword == null ? "" : keyword.trim().toLowerCase(Locale.ROOT);

        List<KnowledgeBase> visible = accessService.filterReadable(
                actor,
                knowledgeBaseMapper.selectByTenant(context.tenantId())
        ).stream()
                .filter(kb -> query.isEmpty()
                        || (kb.getName() != null
                        && kb.getName().toLowerCase(Locale.ROOT).contains(query))
                        || (kb.getDescription() != null
                        && kb.getDescription().toLowerCase(Locale.ROOT).contains(query)))
                .sorted("createdAt".equalsIgnoreCase(sort)
                        ? Comparator.comparing(KnowledgeBase::getCreatedAt).reversed()
                        : Comparator.comparing(KnowledgeBase::getUpdatedAt).reversed())
                .toList();

        int from = Math.min((safePage - 1) * safeSize, visible.size());
        int to = Math.min(from + safeSize, visible.size());
        List<KnowledgeBaseVO> records = visible.subList(from, to).stream()
                .map(this::toVO)
                .toList();
        return PageResponse.of(records, visible.size(), safePage, safeSize);
    }

    @PreAuthorize("hasAuthority('knowledge:read')")
    public KnowledgeBaseVO get(Long id) {
        TenantContext context = TenantContextHolder.require();
        KnowledgeAccessService.Actor actor = accessService.requireActor(context);
        KnowledgeBase kb = knowledgeBaseMapper.selectByIdAndTenant(id, context.tenantId());
        accessService.requireReadable(actor, kb);
        return toVO(kb);
    }

    @PreAuthorize("hasAuthority('knowledge:manage')")
    @Transactional(rollbackFor = Exception.class)
    public KnowledgeBaseVO create(KnowledgeBaseCreateRequest request) {
        TenantContext context = TenantContextHolder.require();
        KnowledgeAccessService.Actor actor = accessService.requireActor(context);

        String name = request.name().trim();
        if (knowledgeBaseMapper.selectByTenantAndName(context.tenantId(), name) != null) {
            throw new BusinessException(ErrorCode.CONFLICT, "知识库名称已存在");
        }

        KnowledgeVisibility visibility = request.visibility() == null
                ? KnowledgeVisibility.ALL
                : request.visibility();
        List<Long> departmentIds = normalizeDepartments(
                context.tenantId(), visibility, request.departmentIds()
        );

        int chunkSize = request.chunkSize() == null ? 512 : request.chunkSize();
        int chunkOverlap = request.chunkOverlap() == null ? 64 : request.chunkOverlap();
        if (chunkOverlap >= chunkSize) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "chunkOverlap 必须小于 chunkSize");
        }
        if (request.embeddingModel() != null
                && !request.embeddingModel().isBlank()
                && !request.embeddingModel().equals(embeddingProvider.model())) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "Embedding 模型与当前部署配置不一致");
        }

        KnowledgeBase kb = new KnowledgeBase();
        kb.setTenantId(context.tenantId());
        kb.setName(name);
        kb.setDescription(trimToNull(request.description()));
        kb.setVisibility(visibility);
        kb.setEmbeddingModel(embeddingProvider.model());
        kb.setEmbeddingDimension(embeddingProvider.dimension());
        kb.setChunkSize(chunkSize);
        kb.setChunkOverlap(chunkOverlap);
        kb.setStatus(KnowledgeBaseStatus.READY);
        kb.setCreatedBy(actor.userId());

        try {
            knowledgeBaseMapper.insert(kb);
        } catch (DuplicateKeyException ex) {
            throw new BusinessException(ErrorCode.CONFLICT, "知识库名称已存在", ex);
        }
        insertDepartments(context.tenantId(), kb.getId(), departmentIds);
        return toVO(kb);
    }

    @PreAuthorize("hasAuthority('knowledge:manage')")
    @Transactional(rollbackFor = Exception.class)
    public KnowledgeBaseVO update(Long id, KnowledgeBaseUpdateRequest request) {
        TenantContext context = TenantContextHolder.require();
        KnowledgeAccessService.Actor actor = accessService.requireActor(context);
        KnowledgeBase kb = knowledgeBaseMapper.selectByIdAndTenant(id, context.tenantId());
        accessService.requireManageable(actor, kb);

        String name = request.name().trim();
        KnowledgeBase sameName = knowledgeBaseMapper.selectByTenantAndName(
                context.tenantId(), name
        );
        if (sameName != null && !sameName.getId().equals(id)) {
            throw new BusinessException(ErrorCode.CONFLICT, "知识库名称已存在");
        }

        KnowledgeVisibility visibility = request.visibility() == null
                ? kb.getVisibility()
                : request.visibility();
        List<Long> departmentIds = normalizeDepartments(
                context.tenantId(), visibility, request.departmentIds()
        );

        kb.setName(name);
        kb.setDescription(trimToNull(request.description()));
        kb.setVisibility(visibility);
        knowledgeBaseMapper.updateById(kb);

        departmentMapper.deleteByKnowledgeBase(id, context.tenantId());
        insertDepartments(context.tenantId(), id, departmentIds);
        return toVO(kb);
    }

    @PreAuthorize("hasAnyAuthority('ROLE_OWNER','ROLE_ADMIN')")
    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id) {
        TenantContext context = TenantContextHolder.require();
        KnowledgeAccessService.Actor actor = accessService.requireActor(context);
        accessService.requireAdmin(actor);
        KnowledgeBase kb = knowledgeBaseMapper.selectByIdAndTenant(id, context.tenantId());
        if (kb == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "知识库不存在");
        }
        if (documentMapper.countActiveByKnowledgeBase(id, context.tenantId()) > 0) {
            throw new BusinessException(ErrorCode.CONFLICT, "仍有处理中的文档，不能删除知识库");
        }
        if (reindexJobMapper.selectActive(context.tenantId(), id) != null) {
            throw new BusinessException(ErrorCode.CONFLICT, "知识库正在执行向量迁移，不能删除");
        }

        List<String> storageKeys = documentMapper.selectStorageKeysByKnowledgeBase(
                id, context.tenantId()
        );
        reindexJobMapper.deleteByKnowledgeBase(context.tenantId(), id);
        knowledgeBaseMapper.deleteById(id);
        storageKeys.forEach(storageService::delete);
    }

    @PreAuthorize("hasAnyAuthority('ROLE_OWNER','ROLE_ADMIN')")
    @Transactional(rollbackFor = Exception.class)
    public int reindex(Long id) {
        TenantContext context = TenantContextHolder.require();
        KnowledgeAccessService.Actor actor = accessService.requireActor(context);
        accessService.requireAdmin(actor);
        KnowledgeBase kb = knowledgeBaseMapper.selectByIdAndTenant(id, context.tenantId());
        if (kb == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "知识库不存在");
        }
        if (documentMapper.countActiveByKnowledgeBase(id, context.tenantId()) > 0) {
            throw new BusinessException(ErrorCode.CONFLICT, "仍有处理中的文档，不能重建索引");
        }
        if (reindexJobMapper.selectActive(context.tenantId(), id) != null) {
            throw new BusinessException(ErrorCode.CONFLICT, "知识库正在执行向量迁移，不能重建索引");
        }
        if (documentMapper.countPublishedByKnowledgeBase(id, context.tenantId()) > 0) {
            throw new BusinessException(
                    ErrorCode.CONFLICT,
                    "知识库存在已发布版本，旧 reindex 会删除 Chunk，已禁用；请使用后续版本化重建流程"
            );
        }
        if (!embeddingProvider.model().equals(kb.getEmbeddingModel())
                || kb.getEmbeddingDimension() == null
                || embeddingProvider.dimension() != kb.getEmbeddingDimension()) {
            throw new BusinessException(
                    ErrorCode.CONFLICT,
                    "知识库 Embedding 模型/维度与当前 Provider 不一致，请使用向量迁移接口"
            );
        }

        List<Document> documents = documentMapper.selectList(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<Document>()
                        .eq(Document::getTenantId, context.tenantId())
                        .eq(Document::getKnowledgeBaseId, id)
        );
        for (Document document : documents) {
            chunkMapper.deleteByDocument(document.getId(), context.tenantId());
            document.setStatus(DocumentStatus.PENDING);
            document.setCurrentStage(DocumentStage.UPLOAD);
            document.setChunkCount(0);
            document.setErrorCode(null);
            document.setErrorMessage(null);
            document.setProcessedAt(null);
            documentMapper.updateById(document);

            DocumentTask task = new DocumentTask();
            task.setTenantId(context.tenantId());
            task.setDocumentId(document.getId());
            task.setTaskType(DocumentTaskType.RETRY);
            task.setStatus(DocumentTaskStatus.PENDING);
            task.setStage(DocumentStage.UPLOAD);
            task.setAttempts(0);
            task.setMaxAttempts(properties.getProcessing().getMaxAttempts());
            task.setAvailableAt(OffsetDateTime.now());
            taskMapper.insert(task);
        }
        return documents.size();
    }

    @PreAuthorize("hasAuthority('knowledge:read')")
    public List<EmbeddingModelVO> embeddingModels() {
        return List.of(new EmbeddingModelVO(
                embeddingProvider.model(),
                "当前部署模型",
                embeddingProvider.model().startsWith("local-hash") ? "local" : "openai",
                embeddingProvider.dimension(),
                true
        ));
    }

    private KnowledgeBaseVO toVO(KnowledgeBase kb) {
        long documentCount = documentMapper.countByKnowledgeBase(
                kb.getId(), kb.getTenantId()
        );
        long chunkCount = documentMapper.sumChunksByKnowledgeBase(
                kb.getId(), kb.getTenantId()
        );
        List<Long> departmentIds = departmentMapper.selectDepartmentIds(
                kb.getId(), kb.getTenantId()
        );
        return new KnowledgeBaseVO(
                kb.getId(),
                kb.getName(),
                kb.getDescription(),
                kb.getVisibility(),
                kb.getEmbeddingModel(),
                kb.getEmbeddingDimension(),
                kb.getChunkSize(),
                kb.getChunkOverlap(),
                kb.getStatus(),
                documentCount,
                chunkCount,
                departmentIds,
                kb.getCreatedBy(),
                kb.getCreatedAt(),
                kb.getUpdatedAt()
        );
    }

    private List<Long> normalizeDepartments(
            Long tenantId,
            KnowledgeVisibility visibility,
            List<Long> departmentIds
    ) {
        if (visibility != KnowledgeVisibility.DEPARTMENT) {
            return List.of();
        }
        if (departmentIds == null || departmentIds.isEmpty()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "部门可见知识库必须选择部门");
        }
        Set<Long> unique = new HashSet<>(departmentIds);
        List<Long> result = new ArrayList<>();
        for (Long departmentId : unique) {
            SysDepartment department = sysDepartmentMapper.selectById(departmentId);
            if (department == null
                    || !tenantId.equals(department.getTenantId())
                    || department.getStatus() != DepartmentStatus.ACTIVE) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "部门不存在或不可用");
            }
            result.add(departmentId);
        }
        return result;
    }

    private void insertDepartments(Long tenantId, Long knowledgeBaseId, List<Long> departmentIds) {
        for (Long departmentId : departmentIds) {
            KnowledgeBaseDepartment relation = new KnowledgeBaseDepartment();
            relation.setTenantId(tenantId);
            relation.setKnowledgeBaseId(knowledgeBaseId);
            relation.setDepartmentId(departmentId);
            departmentMapper.insert(relation);
        }
    }

    private String trimToNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }
}
