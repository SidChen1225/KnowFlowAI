package com.knowflow.chat.rag;

import com.knowflow.common.config.KnowFlowProperties;
import com.knowflow.common.exception.BusinessException;
import com.knowflow.common.exception.ErrorCode;
import com.knowflow.embedding.EmbeddingProvider;
import com.knowflow.embedding.EmbeddingVector;
import com.knowflow.knowledge.entity.KnowledgeBase;
import com.knowflow.knowledge.mapper.KnowledgeBaseMapper;
import com.knowflow.knowledge.service.KnowledgeAccessService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class RagRetriever {

    private final KnowledgeBaseMapper knowledgeBaseMapper;
    private final KnowledgeAccessService accessService;
    private final EmbeddingProvider embeddingProvider;
    private final JdbcTemplate jdbcTemplate;
    private final KnowFlowProperties properties;

    public RetrievalResult retrieve(
            Long tenantId,
            KnowledgeAccessService.Actor actor,
            List<Long> requestedKbIds,
            String question,
            int requestedTopK
    ) {
        List<KnowledgeBase> readable = readableKnowledgeBases(tenantId, actor);
        if (requestedKbIds != null && requestedKbIds.isEmpty()) {
            // An explicitly empty list must not mean "all readable knowledge bases".
            throw new BusinessException(ErrorCode.BAD_REQUEST, "kbIds 不能为空数组");
        }
        if (requestedKbIds != null) {
            Set<Long> requested = Set.copyOf(requestedKbIds);
            Set<Long> readableIds = readable.stream()
                    .map(KnowledgeBase::getId)
                    .collect(Collectors.toSet());
            if (!readableIds.containsAll(requested)) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "无权访问指定的知识库");
            }
            readable = readable.stream()
                    .filter(kb -> requested.contains(kb.getId()))
                    .toList();
        }
        if (readable.isEmpty()) {
            return new RetrievalResult(
                    List.of(), 0, 0, embeddingProvider.model(), 0, "no readable knowledge base"
            );
        }
        requireCompatibleModels(readable);

        long embedStart = System.nanoTime();
        float[] queryVector = embeddingProvider.embed(List.of(question)).getFirst();
        long embeddingLatency = (System.nanoTime() - embedStart) / 1_000_000;

        List<Long> kbIds = readable.stream().map(KnowledgeBase::getId).toList();
        int topK = Math.max(1, Math.min(20, requestedTopK));
        double minScore = properties.getChat().getMinScore();
        boolean localProvider = embeddingProvider.model().startsWith("local-hash");

        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("tenantId", tenantId)
                .addValue("kbIds", kbIds)
                .addValue("vector", EmbeddingVector.literal(queryVector))
                .addValue("question", question)
                .addValue("embeddingModel", embeddingProvider.model())
                .addValue("embeddingDimension", embeddingProvider.dimension())
                .addValue("minScore", minScore)
                .addValue("topK", topK);

        String sql = localProvider
                ? """
                SELECT c.id AS chunk_id,
                       c.document_id,
                       c.knowledge_base_id,
                       c.page_number,
                       c.content,
                       d.file_name AS document_name,
                       kb.name AS kb_name,
                       g.id AS document_group_id,
                       d.version_number AS version_number,
                       similarity(c.content, :question) AS score
                FROM document_chunk c
                JOIN document d
                  ON d.id = c.document_id
                 AND d.tenant_id = c.tenant_id
                JOIN document_group g
                  ON g.id = d.document_group_id
                 AND g.tenant_id = d.tenant_id
                JOIN knowledge_base kb
                  ON kb.id = c.knowledge_base_id
                 AND kb.tenant_id = c.tenant_id
                WHERE c.tenant_id = :tenantId
                  AND c.knowledge_base_id IN (:kbIds)
                  AND c.embedding_model = :embeddingModel
                  AND c.embedding_dimension = :embeddingDimension
                  AND c.embedding_status = 'READY'
                  AND d.status = 'COMPLETED'
                  AND d.lifecycle_status = 'PUBLISHED'
                  AND d.deleted_at IS NULL
                  AND g.deleted_at IS NULL
                  AND g.current_published_version_id = d.id
                  AND (d.expires_at IS NULL OR d.expires_at > now())
                  AND kb.status = 'READY'
                  AND similarity(c.content, :question) >= :minScore
                ORDER BY score DESC, c.id
                LIMIT :topK
                """
                : """
                SELECT c.id AS chunk_id,
                       c.document_id,
                       c.knowledge_base_id,
                       c.page_number,
                       c.content,
                       d.file_name AS document_name,
                       kb.name AS kb_name,
                       g.id AS document_group_id,
                       d.version_number AS version_number,
                       1 - (c.embedding <=> CAST(:vector AS vector)) AS score
                FROM document_chunk c
                JOIN document d
                  ON d.id = c.document_id
                 AND d.tenant_id = c.tenant_id
                JOIN document_group g
                  ON g.id = d.document_group_id
                 AND g.tenant_id = d.tenant_id
                JOIN knowledge_base kb
                  ON kb.id = c.knowledge_base_id
                 AND kb.tenant_id = c.tenant_id
                WHERE c.tenant_id = :tenantId
                  AND c.knowledge_base_id IN (:kbIds)
                  AND c.embedding_model = :embeddingModel
                  AND c.embedding_dimension = :embeddingDimension
                  AND c.embedding_status = 'READY'
                  AND c.embedding IS NOT NULL
                  AND d.status = 'COMPLETED'
                  AND d.lifecycle_status = 'PUBLISHED'
                  AND d.deleted_at IS NULL
                  AND g.deleted_at IS NULL
                  AND g.current_published_version_id = d.id
                  AND (d.expires_at IS NULL OR d.expires_at > now())
                  AND kb.status = 'READY'
                  AND 1 - (c.embedding <=> CAST(:vector AS vector)) >= :minScore
                ORDER BY c.embedding <=> CAST(:vector AS vector)
                LIMIT :topK
                """;

        NamedParameterJdbcTemplate named = new NamedParameterJdbcTemplate(jdbcTemplate);
        List<RagChunk> chunks = named.query(sql, params, (rs, rowNum) -> new RagChunk(
                rs.getLong("chunk_id"),
                rs.getLong("document_id"),
                rs.getLong("knowledge_base_id"),
                (Integer) rs.getObject("page_number"),
                rs.getString("content"),
                rs.getString("document_name"),
                rs.getString("kb_name"),
                clamp(rs.getDouble("score")),
                (Long) rs.getObject("document_group_id"),
                (Integer) rs.getObject("version_number")
        ));

        String filter = "tenant_id=" + tenantId
                + "; kbIds=" + kbIds
                + "; embeddingModel=" + embeddingProvider.model()
                + "; embeddingDimension=" + embeddingProvider.dimension()
                + "; topK=" + topK
                + "; mode=" + (localProvider ? "local-lexical" : "pgvector");
        return new RetrievalResult(
                chunks,
                chunks.size(),
                chunks.size(),
                embeddingProvider.model(),
                embeddingLatency,
                filter
        );
    }

    private void requireCompatibleModels(List<KnowledgeBase> knowledgeBases) {
        List<String> incompatible = knowledgeBases.stream()
                .filter(kb -> !embeddingProvider.model().equals(kb.getEmbeddingModel())
                        || kb.getEmbeddingDimension() == null
                        || embeddingProvider.dimension() != kb.getEmbeddingDimension())
                .map(kb -> kb.getName() + " (" + kb.getEmbeddingModel()
                        + "/" + kb.getEmbeddingDimension() + ")")
                .toList();
        if (!incompatible.isEmpty()) {
            throw new BusinessException(
                    ErrorCode.BAD_REQUEST,
                    "知识库向量模型与当前 Provider 不一致，请先完成迁移: "
                            + String.join(", ", incompatible)
            );
        }
    }

    private List<KnowledgeBase> readableKnowledgeBases(
            Long tenantId,
            KnowledgeAccessService.Actor actor
    ) {
        List<KnowledgeBase> result = new ArrayList<>();
        for (KnowledgeBase kb : knowledgeBaseMapper.selectByTenant(tenantId)) {
            if (accessService.canRead(actor, kb)) {
                result.add(kb);
            }
        }
        return result;
    }

    private double clamp(double score) {
        return Math.max(0.0, Math.min(1.0, score));
    }
}
