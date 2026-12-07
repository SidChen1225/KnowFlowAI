package com.knowflow.document.service;

import com.knowflow.common.config.KnowFlowProperties;
import com.knowflow.common.exception.BusinessException;
import com.knowflow.common.exception.ErrorCode;
import com.knowflow.document.chunk.TextChunk;
import com.knowflow.document.chunk.TextChunker;
import com.knowflow.document.entity.Document;
import com.knowflow.document.entity.DocumentChunk;
import com.knowflow.document.entity.DocumentGroup;
import com.knowflow.document.entity.DocumentTask;
import com.knowflow.document.enums.DocumentStage;
import com.knowflow.document.enums.DocumentStatus;
import com.knowflow.document.enums.DocumentTaskStatus;
import com.knowflow.document.mapper.DocumentChunkMapper;
import com.knowflow.document.mapper.DocumentGroupMapper;
import com.knowflow.document.mapper.DocumentMapper;
import com.knowflow.document.mapper.DocumentTaskMapper;
import com.knowflow.document.parser.DocumentParserRegistry;
import com.knowflow.document.parser.ParsedDocument;
import com.knowflow.embedding.EmbeddingBatch;
import com.knowflow.embedding.EmbeddingProvider;
import com.knowflow.embedding.EmbeddingVector;
import com.knowflow.embedding.migration.EmbeddingReindexJobMapper;
import com.knowflow.knowledge.entity.KnowledgeBase;
import com.knowflow.knowledge.mapper.KnowledgeBaseMapper;
import com.knowflow.settings.service.TenantModelConfigService;
import com.knowflow.storage.StorageService;
import com.knowflow.usage.service.UsageService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

@Service
@RequiredArgsConstructor
public class DocumentPipelineService {

    private final DocumentMapper documentMapper;
    private final DocumentGroupMapper groupMapper;
    private final DocumentChunkMapper chunkMapper;
    private final DocumentTaskMapper taskMapper;
    private final KnowledgeBaseMapper knowledgeBaseMapper;
    private final DocumentLifecycleService lifecycleService;
    private final StorageService storageService;
    private final DocumentParserRegistry parserRegistry;
    private final TextChunker textChunker;
    private final EmbeddingProvider embeddingProvider;
    private final EmbeddingReindexJobMapper reindexJobMapper;
    private final TenantModelConfigService modelConfigService;
    private final UsageService usageService;
    private final KnowFlowProperties properties;

    @Transactional(rollbackFor = Exception.class)
    public void process(DocumentTask task) {
        if (task.getLockVersion() == null
                || task.getStatus() != DocumentTaskStatus.PROCESSING) {
            throw new StaleTaskException(task.getId());
        }
        Document document = documentMapper.selectByIdAndTenant(
                task.getDocumentId(), task.getTenantId()
        );
        if (document == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "文档不存在");
        }
        KnowledgeBase kb = knowledgeBaseMapper.selectByIdAndTenant(
                document.getKnowledgeBaseId(), task.getTenantId()
        );
        if (kb == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "知识库不存在");
        }
        if (reindexJobMapper.selectActive(task.getTenantId(), kb.getId()) != null) {
            throw new BusinessException(
                    ErrorCode.CONFLICT,
                    "知识库正在执行 Embedding 模型迁移，暂不能写入新向量"
            );
        }
        requireCompatibleModel(kb);

        document.setStatus(DocumentStatus.PROCESSING);
        updateStage(document, DocumentStage.SAVE);

        Path path = storageService.resolve(document.getStorageKey());
        if (!Files.exists(path)) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "源文件不存在");
        }

        updateStage(document, DocumentStage.PARSE);
        ParsedDocument parsed = parserRegistry.parse(path, document.getFileExt());
        document.setPageCount(parsed.pageCount());
        documentMapper.updateById(document);

        updateStage(document, DocumentStage.CHUNK);
        TenantModelConfigService.TenantModelConfig modelConfig =
                modelConfigService.forTenant(task.getTenantId());
        List<TextChunk> chunks = textChunker.chunk(
                parsed,
                modelConfig.chunkSize(),
                modelConfig.chunkOverlap(),
                properties.getProcessing().getMaxChunks()
        );
        if (chunks.isEmpty()) {
            throw new BusinessException(ErrorCode.UNPROCESSABLE_ENTITY, "文档没有可索引内容");
        }

        List<DocumentChunk> rows = new ArrayList<>(chunks.size());
        for (TextChunk chunk : chunks) {
            DocumentChunk row = new DocumentChunk();
            row.setTenantId(task.getTenantId());
            row.setKnowledgeBaseId(kb.getId());
            row.setDocumentId(document.getId());
            row.setChunkIndex(chunk.index());
            row.setPageNumber(chunk.pageNumber());
            row.setContent(chunk.content());
            row.setEmbeddingModel(kb.getEmbeddingModel());
            row.setEmbeddingDimension(kb.getEmbeddingDimension());
            row.setEmbeddingStatus("PENDING");
            chunkMapper.insert(row);
            rows.add(row);
        }
        document.setChunkCount(rows.size());
        documentMapper.updateById(document);

        updateStage(document, DocumentStage.EMBEDDING);
        long embeddingStart = System.nanoTime();
        int embeddingTokens = 0;
        int batchSize = Math.max(1, properties.getEmbedding().getBatchSize());
        for (int start = 0; start < chunks.size(); start += batchSize) {
            int end = Math.min(chunks.size(), start + batchSize);
            List<TextChunk> batch = chunks.subList(start, end);
            EmbeddingBatch embedding = embeddingProvider.embedWithUsage(
                    batch.stream().map(TextChunk::content).toList()
            );
            List<float[]> vectors = embedding.vectors();
            embeddingTokens += embedding.inputTokens();
            if (vectors.size() != batch.size()) {
                throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE, "Embedding 返回数量不一致");
            }
            for (int i = 0; i < batch.size(); i++) {
                float[] vector = vectors.get(i);
                if (vector.length != embeddingProvider.dimension()) {
                    throw new BusinessException(
                            ErrorCode.SERVICE_UNAVAILABLE,
                            "Embedding 维度与配置不一致"
                    );
                }
                DocumentChunk row = rows.get(start + i);
                chunkMapper.updateEmbedding(
                        row.getId(),
                        task.getTenantId(),
                        EmbeddingVector.literal(vector),
                        embeddingProvider.model(),
                        embeddingProvider.dimension()
                );
            }
        }

        usageService.recordEmbedding(
                task.getTenantId(),
                embeddingProvider.model(),
                embeddingTokens,
                (int) ((System.nanoTime() - embeddingStart) / 1_000_000),
                true
        );

        updateStage(document, DocumentStage.INDEX);
        long chunkCount = chunkMapper.countByDocument(document.getId(), task.getTenantId());
        long embeddedCount = chunkMapper.countEmbeddedByDocument(
                document.getId(), task.getTenantId()
        );
        if (chunkCount == 0 || chunkCount != embeddedCount) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "索引完整性校验失败");
        }

        document.setChunkCount((int) chunkCount);
        document.setStatus(DocumentStatus.COMPLETED);
        document.setCurrentStage(DocumentStage.DONE);
        document.setErrorCode(null);
        document.setErrorMessage(null);
        document.setProcessedAt(OffsetDateTime.now());
        documentMapper.updateById(document);

        DocumentGroup group = groupMapper.selectByIdAndTenant(
                document.getDocumentGroupId(), task.getTenantId()
        );
        if (group == null) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "逻辑文档不存在");
        }
        lifecycleService.publishInitialVersion(document, group);

        int completed = taskMapper.completeClaimed(
                task.getId(), task.getTenantId(), task.getLockVersion()
        );
        if (completed != 1) {
            throw new StaleTaskException(task.getId());
        }
    }

    private void updateStage(Document document, DocumentStage stage) {
        document.setCurrentStage(stage);
        documentMapper.updateById(document);
    }

    private void requireCompatibleModel(KnowledgeBase kb) {
        if (!embeddingProvider.model().equals(kb.getEmbeddingModel())
                || kb.getEmbeddingDimension() == null
                || embeddingProvider.dimension() != kb.getEmbeddingDimension()) {
            throw new BusinessException(
                    ErrorCode.CONFLICT,
                    "知识库 Embedding 模型/维度与当前 Provider 不一致，请先完成向量迁移"
            );
        }
    }
}
