package com.knowflow.embedding.migration;

import com.knowflow.common.exception.BusinessException;
import com.knowflow.common.exception.ErrorCode;
import com.knowflow.document.mapper.DocumentMapper;
import com.knowflow.embedding.EmbeddingProvider;
import com.knowflow.knowledge.entity.KnowledgeBase;
import com.knowflow.knowledge.mapper.KnowledgeBaseMapper;
import com.knowflow.knowledge.service.KnowledgeAccessService;
import com.knowflow.tenant.context.TenantContext;
import com.knowflow.tenant.context.TenantContextHolder;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class EmbeddingReindexService {

    private final EmbeddingReindexJobMapper jobMapper;
    private final KnowledgeBaseMapper knowledgeBaseMapper;
    private final DocumentMapper documentMapper;
    private final KnowledgeAccessService accessService;
    private final EmbeddingProvider embeddingProvider;

    @PreAuthorize("hasAnyAuthority('ROLE_OWNER','ROLE_ADMIN')")
    @Transactional(rollbackFor = Exception.class)
    public EmbeddingReindexJob start(Long knowledgeBaseId) {
        TenantContext context = TenantContextHolder.require();
        KnowledgeAccessService.Actor actor = accessService.requireActor(context);
        accessService.requireAdmin(actor);

        KnowledgeBase kb = knowledgeBaseMapper.selectByIdAndTenant(
                knowledgeBaseId, context.tenantId()
        );
        if (kb == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "知识库不存在");
        }
        if (jobMapper.selectActive(context.tenantId(), knowledgeBaseId) != null) {
            throw new BusinessException(ErrorCode.CONFLICT, "该知识库已有进行中的向量迁移任务");
        }
        if (documentMapper.countActiveByKnowledgeBase(knowledgeBaseId, context.tenantId()) > 0) {
            throw new BusinessException(ErrorCode.CONFLICT, "仍有处理中的文档，不能开始向量迁移");
        }
        if (embeddingProvider.model().equals(kb.getEmbeddingModel())
                && kb.getEmbeddingDimension() != null
                && kb.getEmbeddingDimension() == embeddingProvider.dimension()) {
            throw new BusinessException(ErrorCode.CONFLICT, "知识库已经是当前 Embedding 模型");
        }

        long total = jobMapper.countSourceChunks(
                context.tenantId(), knowledgeBaseId, kb.getEmbeddingModel()
        );
        if (total == 0) {
            throw new BusinessException(ErrorCode.CONFLICT, "没有可迁移的历史向量");
        }

        EmbeddingReindexJob job = new EmbeddingReindexJob();
        job.setTenantId(context.tenantId());
        job.setKnowledgeBaseId(knowledgeBaseId);
        job.setSourceEmbeddingModel(kb.getEmbeddingModel());
        job.setTargetEmbeddingModel(embeddingProvider.model());
        job.setTargetEmbeddingDimension(embeddingProvider.dimension());
        job.setTotalChunks(total);
        job.setProcessedChunks(0L);
        job.setFailedChunks(0L);
        job.setStatus(EmbeddingReindexStatus.PENDING.name());
        try {
            jobMapper.insert(job);
        } catch (DuplicateKeyException ex) {
            throw new BusinessException(ErrorCode.CONFLICT, "该知识库已有进行中的向量迁移任务", ex);
        }
        return job;
    }

    @PreAuthorize("hasAuthority('knowledge:read')")
    public EmbeddingReindexJob latest(Long knowledgeBaseId) {
        TenantContext context = TenantContextHolder.require();
        KnowledgeAccessService.Actor actor = accessService.requireActor(context);
        KnowledgeBase kb = knowledgeBaseMapper.selectByIdAndTenant(
                knowledgeBaseId, context.tenantId()
        );
        accessService.requireReadable(actor, kb);
        return jobMapper.selectLatest(context.tenantId(), knowledgeBaseId);
    }
}
