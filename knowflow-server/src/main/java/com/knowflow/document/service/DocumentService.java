package com.knowflow.document.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.knowflow.common.config.KnowFlowProperties;
import com.knowflow.common.exception.BusinessException;
import com.knowflow.common.exception.ErrorCode;
import com.knowflow.common.response.PageResponse;
import com.knowflow.document.entity.Document;
import com.knowflow.document.entity.DocumentGroup;
import com.knowflow.document.entity.DocumentTask;
import com.knowflow.document.enums.DocumentStage;
import com.knowflow.document.enums.DocumentStatus;
import com.knowflow.document.enums.DocumentTaskStatus;
import com.knowflow.document.enums.DocumentTaskType;
import com.knowflow.document.mapper.DocumentChunkMapper;
import com.knowflow.document.mapper.DocumentGroupMapper;
import com.knowflow.document.mapper.DocumentMapper;
import com.knowflow.document.mapper.DocumentTaskMapper;
import com.knowflow.document.vo.DocumentStatusVO;
import com.knowflow.document.vo.DocumentVO;
import com.knowflow.embedding.EmbeddingProvider;
import com.knowflow.embedding.migration.EmbeddingReindexJobMapper;
import com.knowflow.knowledge.entity.KnowledgeBase;
import com.knowflow.knowledge.mapper.KnowledgeBaseMapper;
import com.knowflow.knowledge.service.KnowledgeAccessService;
import com.knowflow.storage.StorageService;
import com.knowflow.storage.StoredFile;
import com.knowflow.tenant.context.TenantContext;
import com.knowflow.tenant.context.TenantContextHolder;
import com.knowflow.tenant.enums.TenantPermission;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;

@Service
@RequiredArgsConstructor
public class DocumentService {

    private final DocumentMapper documentMapper;
    private final DocumentGroupMapper groupMapper;
    private final DocumentChunkMapper chunkMapper;
    private final DocumentTaskMapper taskMapper;
    private final KnowledgeBaseMapper knowledgeBaseMapper;
    private final DocumentLifecycleService lifecycleService;
    private final KnowledgeAccessService accessService;
    private final StorageService storageService;
    private final EmbeddingProvider embeddingProvider;
    private final EmbeddingReindexJobMapper reindexJobMapper;
    private final KnowFlowProperties properties;

    @PreAuthorize("hasAuthority('knowledge:read')")
    public PageResponse<DocumentVO> list(
            Long knowledgeBaseId,
            int page,
            int size,
            String keyword,
            DocumentStatus status
    ) {
        TenantContext context = TenantContextHolder.require();
        KnowledgeAccessService.Actor actor = accessService.requireActor(context);
        KnowledgeBase kb = requireKnowledgeBase(context.tenantId(), knowledgeBaseId);
        accessService.requireReadable(actor, kb);

        int safePage = Math.max(1, page);
        int safeSize = Math.min(100, Math.max(1, size));
        LambdaQueryWrapper<Document> query = new LambdaQueryWrapper<Document>()
                .eq(Document::getTenantId, context.tenantId())
                .eq(Document::getKnowledgeBaseId, knowledgeBaseId)
                .isNull(Document::getDeletedAt)
                .like(StringUtils.hasText(keyword), Document::getFileName, keyword)
                .eq(status != null, Document::getStatus, status)
                .orderByDesc(Document::getCreatedAt);
        Page<Document> result = documentMapper.selectPage(
                new Page<>(safePage, safeSize), query
        );
        return PageResponse.of(result, document -> toVO(document, kb.getName()));
    }

    @PreAuthorize("hasAuthority('knowledge:read')")
    public DocumentVO get(Long documentId) {
        TenantContext context = TenantContextHolder.require();
        KnowledgeAccessService.Actor actor = accessService.requireActor(context);
        Document document = requireDocument(context.tenantId(), documentId);
        KnowledgeBase kb = requireKnowledgeBase(context.tenantId(), document.getKnowledgeBaseId());
        accessService.requireReadable(actor, kb);
        return toVO(document, kb.getName());
    }

    @PreAuthorize("hasAuthority('knowledge:read')")
    public DocumentStatusVO status(Long documentId) {
        DocumentVO view = get(documentId);
        return new DocumentStatusVO(
                view.id(),
                view.status(),
                view.currentStage(),
                view.stageStep(),
                view.progress(),
                view.pageCount(),
                view.chunkCount(),
                view.errorCode(),
                view.errorMessage()
        );
    }

    @PreAuthorize("hasAuthority('document:manage')")
    @Transactional(rollbackFor = Exception.class)
    public DocumentVO upload(Long knowledgeBaseId, MultipartFile file) {
        TenantContext context = TenantContextHolder.require();
        KnowledgeAccessService.Actor actor = accessService.requireActor(context);
        KnowledgeBase kb = requireKnowledgeBase(context.tenantId(), knowledgeBaseId);
        accessService.requireReadable(actor, kb);
        requireDocumentManager(actor);
        requireEmbeddingWritable(kb);

        StoredFile stored = storageService.store(context.tenantId(), knowledgeBaseId, file);
        try {
            DocumentGroup group = new DocumentGroup();
            group.setTenantId(context.tenantId());
            group.setKnowledgeBaseId(knowledgeBaseId);
            group.setTitle(safeFileName(file.getOriginalFilename()));
            group.setLockVersion(0);
            group.setCreatedBy(actor.userId());
            groupMapper.insert(group);

            Document document = new Document();
            document.setTenantId(context.tenantId());
            document.setKnowledgeBaseId(knowledgeBaseId);
            document.setDocumentGroupId(group.getId());
            document.setVersionNumber(1);
            document.setLifecycleStatus("DRAFT");
            document.setLockVersion(0);
            document.setFileName(safeFileName(file.getOriginalFilename()));
            document.setFileExt(stored.extension());
            document.setMimeType(file.getContentType() == null
                    ? "application/octet-stream"
                    : file.getContentType());
            document.setFileSize(stored.size());
            document.setStorageKey(stored.storageKey());
            document.setChecksumSha256(stored.checksumSha256());
            document.setStatus(DocumentStatus.PENDING);
            document.setCurrentStage(DocumentStage.UPLOAD);
            document.setChunkCount(0);
            document.setCreatedBy(actor.userId());
            documentMapper.insert(document);

            DocumentTask task = new DocumentTask();
            task.setTenantId(context.tenantId());
            task.setDocumentId(document.getId());
            task.setTaskType(DocumentTaskType.PROCESS);
            task.setStatus(DocumentTaskStatus.PENDING);
            task.setStage(DocumentStage.UPLOAD);
            task.setAttempts(0);
            task.setMaxAttempts(properties.getProcessing().getMaxAttempts());
            task.setAvailableAt(OffsetDateTime.now());
            task.setNextPublishAt(OffsetDateTime.now());
            task.setPublishAttempts(0);
            task.setLockVersion(0L);
            taskMapper.insert(task);

            return toVO(document, kb.getName());
        } catch (RuntimeException ex) {
            storageService.delete(stored.storageKey());
            throw ex;
        }
    }

    @PreAuthorize("hasAuthority('document:manage')")
    @Transactional(rollbackFor = Exception.class)
    public DocumentVO retry(Long documentId) {
        TenantContext context = TenantContextHolder.require();
        KnowledgeAccessService.Actor actor = accessService.requireActor(context);
        Document document = requireDocument(context.tenantId(), documentId);
        KnowledgeBase kb = requireKnowledgeBase(context.tenantId(), document.getKnowledgeBaseId());
        accessService.requireReadable(actor, kb);
        requireDocumentManager(actor);
        requireEmbeddingWritable(kb);

        if (document.getStatus() != DocumentStatus.FAILED) {
            throw new BusinessException(ErrorCode.CONFLICT, "只有失败文档可以重试");
        }
        if (!"DRAFT".equals(document.getLifecycleStatus())
                && !"REJECTED".equals(document.getLifecycleStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "已发布版本不能直接重试");
        }

        chunkMapper.deleteByDocument(documentId, context.tenantId());
        document.setStatus(DocumentStatus.PENDING);
        document.setCurrentStage(DocumentStage.UPLOAD);
        document.setChunkCount(0);
        document.setErrorCode(null);
        document.setErrorMessage(null);
        document.setProcessedAt(null);
        documentMapper.updateById(document);

        DocumentTask task = new DocumentTask();
        task.setTenantId(context.tenantId());
        task.setDocumentId(documentId);
        task.setTaskType(DocumentTaskType.RETRY);
        task.setStatus(DocumentTaskStatus.PENDING);
        task.setStage(DocumentStage.UPLOAD);
        task.setAttempts(0);
        task.setMaxAttempts(properties.getProcessing().getMaxAttempts());
        task.setAvailableAt(OffsetDateTime.now());
        task.setNextPublishAt(OffsetDateTime.now());
        task.setPublishAttempts(0);
        task.setLockVersion(0L);
        taskMapper.insert(task);
        return toVO(document, kb.getName());
    }

    @PreAuthorize("hasAuthority('document:manage')")
    @Transactional(rollbackFor = Exception.class)
    public void delete(Long documentId) {
        TenantContext context = TenantContextHolder.require();
        KnowledgeAccessService.Actor actor = accessService.requireActor(context);
        Document document = requireDocument(context.tenantId(), documentId);
        KnowledgeBase kb = requireKnowledgeBase(context.tenantId(), document.getKnowledgeBaseId());
        accessService.requireReadable(actor, kb);
        requireDocumentManager(actor);

        if (document.getStatus() == DocumentStatus.PENDING
                || document.getStatus() == DocumentStatus.PROCESSING) {
            throw new BusinessException(ErrorCode.CONFLICT, "文档正在处理中，不能删除");
        }
        lifecycleService.softDelete(document, actor);
    }

    private Document requireDocument(Long tenantId, Long documentId) {
        Document document = documentMapper.selectByIdAndTenant(documentId, tenantId);
        if (document == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "文档不存在");
        }
        return document;
    }

    private void requireEmbeddingWritable(KnowledgeBase kb) {
        if (reindexJobMapper.selectActive(kb.getTenantId(), kb.getId()) != null) {
            throw new BusinessException(
                    ErrorCode.CONFLICT,
                    "知识库正在执行 Embedding 模型迁移，暂不能上传或重试文档"
            );
        }
        if (!embeddingProvider.model().equals(kb.getEmbeddingModel())
                || kb.getEmbeddingDimension() == null
                || embeddingProvider.dimension() != kb.getEmbeddingDimension()) {
            throw new BusinessException(
                    ErrorCode.CONFLICT,
                    "知识库 Embedding 模型/维度与当前 Provider 不一致，请先完成向量迁移"
            );
        }
    }

    private KnowledgeBase requireKnowledgeBase(Long tenantId, Long id) {
        KnowledgeBase kb = knowledgeBaseMapper.selectByIdAndTenant(id, tenantId);
        if (kb == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "知识库不存在");
        }
        return kb;
    }

    private void requireDocumentManager(KnowledgeAccessService.Actor actor) {
        if (!actor.role().hasPermission(TenantPermission.DOCUMENT_MANAGE)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "无权管理文档");
        }
    }

    private String safeFileName(String original) {
        if (!StringUtils.hasText(original)) {
            return "unnamed";
        }
        String name = original.replace('\\', '/');
        int slash = name.lastIndexOf('/');
        return slash >= 0 ? name.substring(slash + 1) : name;
    }

    private DocumentVO toVO(Document document, String kbName) {
        return new DocumentVO(
                document.getId(),
                document.getKnowledgeBaseId(),
                kbName,
                document.getFileName(),
                document.getFileExt(),
                document.getMimeType(),
                document.getFileSize(),
                document.getStatus(),
                document.getCurrentStage(),
                document.getCurrentStage().getStep(),
                document.getCurrentStage().getProgress(),
                document.getPageCount(),
                document.getChunkCount(),
                document.getErrorCode(),
                document.getErrorMessage(),
                document.getCreatedBy(),
                document.getCreatedAt(),
                document.getUpdatedAt(),
                document.getProcessedAt(),
                document.getDocumentGroupId(),
                document.getVersionNumber(),
                document.getLifecycleStatus(),
                isCurrentPublished(document)
        );
    }

    private boolean isCurrentPublished(Document document) {
        if (document.getDocumentGroupId() == null
                || !"PUBLISHED".equals(document.getLifecycleStatus())) {
            return false;
        }
        DocumentGroup group = groupMapper.selectByIdAndTenant(
                document.getDocumentGroupId(), document.getTenantId()
        );
        return group != null && document.getId().equals(group.getCurrentPublishedVersionId());
    }
}
