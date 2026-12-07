package com.knowflow.dashboard.service;

import com.knowflow.chat.provider.ChatProvider;
import com.knowflow.chat.service.ConversationService;
import com.knowflow.chat.vo.ConversationVO;
import com.knowflow.dashboard.vo.DashboardDocumentVO;
import com.knowflow.dashboard.vo.DashboardKbVO;
import com.knowflow.dashboard.vo.DashboardStatsVO;
import com.knowflow.rerank.RerankProvider;
import com.knowflow.tenant.context.TenantContext;
import com.knowflow.tenant.context.TenantContextHolder;
import com.knowflow.usage.vo.UsageTrendPointVO;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class DashboardService {

    private final JdbcTemplate jdbcTemplate;
    private final ChatProvider chatProvider;
    private final RerankProvider rerankProvider;
    private final ConversationService conversationService;

    @PreAuthorize("hasAuthority('chat:use')")
    public DashboardStatsVO stats() {
        TenantContext context = TenantContextHolder.require();
        long tenantId = context.tenantId();

        Map<String, Object> counts = jdbcTemplate.queryForMap("""
                SELECT
                  (SELECT count(*) FROM knowledge_base WHERE tenant_id = ?) AS kb_count,
                  (SELECT count(*) FROM document WHERE tenant_id = ?) AS doc_count,
                  (SELECT count(*) FROM document WHERE tenant_id = ? AND status = 'COMPLETED') AS searchable,
                  (SELECT count(*) FROM document WHERE tenant_id = ? AND status IN ('PENDING','PROCESSING')) AS running,
                  (SELECT count(*) FROM document WHERE tenant_id = ? AND status = 'FAILED') AS failed,
                  (SELECT count(*) FROM document_chunk WHERE tenant_id = ?) AS chunks,
                  (SELECT count(*) FROM chat_conversation WHERE tenant_id = ?) AS conversations,
                  (SELECT count(*) FROM ai_usage_record WHERE tenant_id = ? AND usage_type = 'CHAT') AS queries
                """, tenantId, tenantId, tenantId, tenantId, tenantId, tenantId, tenantId, tenantId);

        long kbCount = number(counts.get("kb_count"));
        long docCount = number(counts.get("doc_count"));
        long searchable = number(counts.get("searchable"));
        long running = number(counts.get("running"));
        long failed = number(counts.get("failed"));
        long chunks = number(counts.get("chunks"));
        long conversations = number(counts.get("conversations"));
        long queries = number(counts.get("queries"));

        List<DashboardKbVO> recentKbs = new ArrayList<>();
        jdbcTemplate.query("""
                SELECT kb.id, kb.name, kb.visibility, kb.status, kb.updated_at,
                       (SELECT count(*) FROM document d
                        WHERE d.knowledge_base_id = kb.id AND d.tenant_id = kb.tenant_id) AS doc_count,
                       (SELECT count(*) FROM document_chunk c
                        WHERE c.knowledge_base_id = kb.id AND c.tenant_id = kb.tenant_id) AS chunk_count
                FROM knowledge_base kb
                WHERE kb.tenant_id = ?
                ORDER BY kb.updated_at DESC
                LIMIT 5
                """, (rs, rowNum) -> {
            recentKbs.add(new DashboardKbVO(
                    rs.getLong("id"),
                    rs.getString("name"),
                    Enum.valueOf(com.knowflow.knowledge.enums.KnowledgeVisibility.class,
                            rs.getString("visibility")),
                    Enum.valueOf(com.knowflow.knowledge.enums.KnowledgeBaseStatus.class,
                            rs.getString("status")),
                    rs.getLong("doc_count"),
                    rs.getLong("chunk_count"),
                    rs.getObject("updated_at", OffsetDateTime.class)
            ));
            return null;
        }, tenantId);

        List<DashboardDocumentVO> recentDocs = new ArrayList<>();
        jdbcTemplate.query("""
                SELECT id, knowledge_base_id, file_name, file_ext, status, chunk_count, created_at
                FROM document
                WHERE tenant_id = ?
                ORDER BY created_at DESC
                LIMIT 5
                """, (rs, rowNum) -> {
            recentDocs.add(new DashboardDocumentVO(
                    rs.getLong("id"),
                    rs.getLong("knowledge_base_id"),
                    rs.getString("file_name"),
                    rs.getString("file_ext").toUpperCase(),
                    rs.getString("status"),
                    rs.getInt("chunk_count"),
                    rs.getObject("created_at", OffsetDateTime.class)
            ));
            return null;
        }, tenantId);

        List<ConversationVO> recentConversations = conversationService
                .list(tenantId, context.userId())
                .stream()
                .limit(5)
                .toList();

        return new DashboardStatsVO(
                kbCount,
                kbCount,
                docCount,
                searchable,
                running,
                failed,
                conversations,
                queries,
                chunks,
                chatProvider.model(),
                true,
                rerankProvider.model(),
                trend(tenantId),
                recentKbs,
                recentDocs,
                recentConversations
        );
    }

    private List<UsageTrendPointVO> trend(long tenantId) {
        Map<String, UsageTrendPointVO> indexed = new LinkedHashMap<>();
        OffsetDateTime start = OffsetDateTime.now().minusDays(6)
                .withHour(0).withMinute(0).withSecond(0).withNano(0);
        jdbcTemplate.query("""
                SELECT to_char(created_at::date, 'YYYY-MM-DD') AS day,
                       count(*) AS calls,
                       coalesce(sum(input_tokens), 0) AS input_tokens,
                       coalesce(sum(output_tokens), 0) AS output_tokens
                FROM ai_usage_record
                WHERE tenant_id = ? AND created_at >= ?
                GROUP BY created_at::date
                ORDER BY created_at::date
                """, (rs, rowNum) -> {
            indexed.put(rs.getString("day"), new UsageTrendPointVO(
                    rs.getString("day"),
                    rs.getString("day").substring(5),
                    rs.getLong("calls"),
                    rs.getLong("input_tokens"),
                    rs.getLong("output_tokens")
            ));
            return null;
        }, tenantId, start);
        List<UsageTrendPointVO> result = new ArrayList<>();
        OffsetDateTime cursor = start;
        for (int i = 0; i < 7; i++) {
            String key = cursor.format(DateTimeFormatter.ISO_LOCAL_DATE);
            result.add(indexed.getOrDefault(
                    key,
                    new UsageTrendPointVO(key, key.substring(5), 0, 0, 0)
            ));
            cursor = cursor.plusDays(1);
        }
        return result;
    }

    private long number(Object value) {
        return value == null ? 0 : ((Number) value).longValue();
    }
}
