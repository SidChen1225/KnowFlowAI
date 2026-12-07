package com.knowflow.embedding.migration;

import com.knowflow.document.entity.DocumentChunk;
import com.knowflow.embedding.EmbeddingBatch;
import com.knowflow.embedding.EmbeddingProvider;
import com.knowflow.embedding.EmbeddingVector;
import com.knowflow.knowledge.entity.KnowledgeBase;
import com.knowflow.knowledge.mapper.KnowledgeBaseMapper;
import com.knowflow.usage.service.UsageService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.OffsetDateTime;
import java.util.List;

@Slf4j
@Component
@RequiredArgsConstructor
public class EmbeddingReindexWorker {

    private static final int BATCH_SIZE = 32;

    private final EmbeddingReindexJobMapper jobMapper;
    private final KnowledgeBaseMapper knowledgeBaseMapper;
    private final EmbeddingProvider embeddingProvider;
    private final UsageService usageService;
    private final PlatformTransactionManager transactionManager;

    @Scheduled(fixedDelayString = "${knowflow.embedding.reindex-interval-ms:2000}")
    public void tick() {
        try {
            recoverStaleRunning();
            EmbeddingReindexJob job = claimNext();
            if (job != null) {
                process(job);
            }
        } catch (RuntimeException ex) {
            log.error("Embedding reindex worker tick failed", ex);
        }
    }

    private void recoverStaleRunning() {
        new TransactionTemplate(transactionManager).executeWithoutResult(status ->
                jobMapper.recoverStaleRunning(OffsetDateTime.now().minusMinutes(5))
        );
    }

    private EmbeddingReindexJob claimNext() {
        return new TransactionTemplate(transactionManager).execute(status -> {
            EmbeddingReindexJob job = jobMapper.claimNextPending();
            if (job == null) {
                return null;
            }
            if (jobMapper.markRunning(job.getId()) != 1) {
                return null;
            }
            job.setStatus(EmbeddingReindexStatus.RUNNING.name());
            return job;
        });
    }

    private void process(EmbeddingReindexJob job) {
        if (!embeddingProvider.model().equals(job.getTargetEmbeddingModel())
                || embeddingProvider.dimension() != job.getTargetEmbeddingDimension()) {
            fail(job, "当前 Embedding Provider 已变化，迁移任务目标模型不再匹配");
            return;
        }

        long processed = job.getProcessedChunks() == null ? 0 : job.getProcessedChunks();
        long failed = job.getFailedChunks() == null ? 0 : job.getFailedChunks();
        while (true) {
            EmbeddingReindexJob current = jobMapper.selectById(job.getId());
            if (current == null
                    || !EmbeddingReindexStatus.RUNNING.name().equals(current.getStatus())) {
                return;
            }

            List<DocumentChunk> chunks = jobMapper.selectSourceChunks(
                    job.getTenantId(),
                    job.getKnowledgeBaseId(),
                    job.getSourceEmbeddingModel(),
                    BATCH_SIZE
            );
            if (chunks.isEmpty()) {
                break;
            }

            EmbeddingBatch batch;
            long start = System.nanoTime();
            try {
                batch = embeddingProvider.embedWithUsage(
                        chunks.stream().map(DocumentChunk::getContent).toList()
                );
            } catch (RuntimeException ex) {
                failed += chunks.size();
                String message = "Embedding 批次失败: " + safeMessage(ex);
                jobMapper.updateProgress(job.getId(), processed, failed, message);
                fail(job, message);
                return;
            }

            if (batch.vectors().size() != chunks.size()) {
                failed += chunks.size();
                String message = "Embedding 返回数量不一致";
                jobMapper.updateProgress(job.getId(), processed, failed, message);
                fail(job, message);
                return;
            }

            for (int i = 0; i < chunks.size(); i++) {
                float[] vector = batch.vectors().get(i);
                if (vector.length != job.getTargetEmbeddingDimension()) {
                    failed += chunks.size() - i;
                    String message = "Embedding 维度与目标维度不一致";
                    jobMapper.updateProgress(job.getId(), processed, failed, message);
                    fail(job, message);
                    return;
                }
                int updated = jobMapper.updateMigratedChunk(
                        chunks.get(i).getId(),
                        job.getTenantId(),
                        job.getKnowledgeBaseId(),
                        job.getSourceEmbeddingModel(),
                        job.getTargetEmbeddingModel(),
                        job.getTargetEmbeddingDimension(),
                        EmbeddingVector.literal(vector)
                );
                if (updated == 1) {
                    processed++;
                } else {
                    failed++;
                }
            }

            jobMapper.updateProgress(job.getId(), processed, failed, failed == 0 ? null : "部分 Chunk 更新失败");
            usageService.recordEmbedding(
                    job.getTenantId(),
                    job.getTargetEmbeddingModel(),
                    batch.inputTokens(),
                    (int) ((System.nanoTime() - start) / 1_000_000),
                    true
            );
            log.info(
                    "Embedding reindex job {} progress: {}/{} processed, {} failed, usageSource={}",
                    job.getId(), processed, job.getTotalChunks(), failed, batch.usageSource()
            );
        }

        long remaining = jobMapper.countSourceChunks(
                job.getTenantId(),
                job.getKnowledgeBaseId(),
                job.getSourceEmbeddingModel()
        );
        if (remaining > 0 || failed > 0) {
            fail(job, "仍有 " + remaining + " 个旧模型 Chunk，失败 " + failed + " 个");
            return;
        }

        KnowledgeBase kb = knowledgeBaseMapper.selectByIdAndTenant(
                job.getKnowledgeBaseId(), job.getTenantId()
        );
        if (kb == null) {
            fail(job, "知识库不存在");
            return;
        }
        kb.setEmbeddingModel(job.getTargetEmbeddingModel());
        kb.setEmbeddingDimension(job.getTargetEmbeddingDimension());
        knowledgeBaseMapper.updateById(kb);
        jobMapper.markCompleted(job.getId());
        log.info("Embedding reindex job {} completed for KB {}", job.getId(), kb.getId());
    }

    private void fail(EmbeddingReindexJob job, String message) {
        jobMapper.markFailed(job.getId(), safeMessage(message));
        log.warn("Embedding reindex job {} failed: {}", job.getId(), message);
    }

    private String safeMessage(Throwable ex) {
        String message = ex.getMessage();
        if (message == null || message.isBlank()) {
            return ex.getClass().getSimpleName();
        }
        return message.length() > 1000 ? message.substring(0, 1000) : message;
    }

    private String safeMessage(String message) {
        if (message == null) {
            return null;
        }
        return message.length() > 1000 ? message.substring(0, 1000) : message;
    }
}
