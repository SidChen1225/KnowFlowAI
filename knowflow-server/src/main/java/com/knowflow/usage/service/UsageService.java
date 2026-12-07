package com.knowflow.usage.service;

import com.knowflow.common.config.KnowFlowProperties;
import com.knowflow.common.exception.BusinessException;
import com.knowflow.common.exception.ErrorCode;
import com.knowflow.tenant.context.TenantContext;
import com.knowflow.tenant.context.TenantContextHolder;
import com.knowflow.usage.entity.AiUsageRecord;
import com.knowflow.usage.enums.UsageType;
import com.knowflow.usage.mapper.AiUsageRecordMapper;
import com.knowflow.usage.vo.KbUsageVO;
import com.knowflow.usage.vo.MemberUsageVO;
import com.knowflow.usage.vo.ModelUsageVO;
import com.knowflow.usage.vo.UsageKpiVO;
import com.knowflow.usage.vo.UsageQuotaVO;
import com.knowflow.usage.vo.UsageStatsVO;
import com.knowflow.usage.vo.UsageTrendPointVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class UsageService {

    private static final String[] COLORS = {
            "#0f172a", "#4f46e5", "#0d9488", "#d97706", "#b91c1c", "#64748b"
    };

    private final AiUsageRecordMapper usageMapper;
    private final JdbcTemplate jdbcTemplate;
    private final KnowFlowProperties properties;

    public void recordChat(
            Long tenantId,
            Long userId,
            Long applicationId,
            Long conversationId,
            String model,
            int inputTokens,
            int outputTokens,
            int latencyMs,
            boolean success,
            String errorCode
    ) {
        record(
                tenantId, userId, applicationId, conversationId,
                UsageType.CHAT, model, inputTokens, outputTokens, latencyMs,
                success, errorCode
        );
    }

    public void recordEmbedding(
            Long tenantId,
            String model,
            int tokens,
            int latencyMs,
            boolean success
    ) {
        record(
                tenantId, null, null, null,
                UsageType.EMBEDDING, model, tokens, 0, latencyMs,
                success, null
        );
    }

    public void recordRerank(
            Long tenantId,
            Long userId,
            Long applicationId,
            Long conversationId,
            String model,
            int tokens,
            int latencyMs,
            boolean success
    ) {
        record(
                tenantId, userId, applicationId, conversationId,
                UsageType.RERANK, model, tokens, 0, latencyMs,
                success, null
        );
    }

    public void record(
            Long tenantId,
            Long userId,
            Long applicationId,
            Long conversationId,
            UsageType type,
            String model,
            int inputTokens,
            int outputTokens,
            int latencyMs,
            boolean success,
            String errorCode
    ) {
        try {
            AiUsageRecord record = new AiUsageRecord();
            record.setTenantId(tenantId);
            record.setUserId(userId);
            record.setApplicationId(applicationId);
            record.setConversationId(conversationId);
            record.setUsageType(type);
            record.setModel(model == null || model.isBlank() ? "unknown" : model);
            record.setInputTokens(Math.max(0, inputTokens));
            record.setOutputTokens(Math.max(0, outputTokens));
            record.setTotalTokens(Math.max(0, inputTokens) + Math.max(0, outputTokens));
            record.setLatencyMs(Math.max(0, latencyMs));
            record.setSuccess(success);
            record.setErrorCode(errorCode);
            usageMapper.insert(record);
        } catch (RuntimeException ex) {
            // Usage accounting must never break the user request.
            log.warn("Failed to record AI usage: {}", ex.getMessage());
        }
    }

    @PreAuthorize("hasAuthority('usage:read')")
    public UsageStatsVO stats(String range) {
        TenantContext context = TenantContextHolder.require();
        RangeSpec spec = rangeSpec(range);
        OffsetDateTime start = spec.start();

        Map<String, Object> total = jdbcTemplate.queryForMap("""
                SELECT count(*) AS calls,
                       coalesce(sum(total_tokens), 0) AS tokens,
                       coalesce(sum(input_tokens), 0) AS input_tokens,
                       coalesce(sum(output_tokens), 0) AS output_tokens,
                       coalesce(avg(latency_ms), 0) AS avg_latency,
                       coalesce(sum(CASE WHEN success THEN 1 ELSE 0 END), 0) AS success_count
                FROM ai_usage_record
                WHERE tenant_id = ?
                  AND created_at >= ?
                """, context.tenantId(), start);

        long calls = ((Number) total.get("calls")).longValue();
        long tokens = ((Number) total.get("tokens")).longValue();
        long success = ((Number) total.get("success_count")).longValue();
        double avgLatency = ((Number) total.get("avg_latency")).doubleValue();
        double successRate = calls == 0 ? 1.0 : (double) success / calls;
        long inputTokens = ((Number) total.get("input_tokens")).longValue();
        long outputTokens = ((Number) total.get("output_tokens")).longValue();

        List<UsageKpiVO> kpis = List.of(
                new UsageKpiVO("calls", "AI 调用", String.valueOf(calls), "次",
                        "CHAT + EMBEDDING + RERANK", "brand"),
                new UsageKpiVO("tokens", "Token 消耗", formatCompact(tokens), "",
                        "输入 " + formatCompact(inputTokens) + " / 输出 " + formatCompact(outputTokens),
                        "indigo"),
                new UsageKpiVO("success", "成功率", String.format("%.1f", successRate * 100), "%",
                        "租户内全部调用", "emerald"),
                new UsageKpiVO("latency", "平均延迟", String.format("%.0f", avgLatency), "ms",
                        "Provider 调用延迟", "amber")
        );

        List<UsageTrendPointVO> trend = trend(context.tenantId(), start, spec.days());
        List<ModelUsageVO> modelDistribution = modelDistribution(context.tenantId(), start, calls);
        List<MemberUsageVO> memberRanking = memberRanking(context.tenantId(), start);
        long limit = properties.getUsage().getMonthlyTokenLimit();
        UsageQuotaVO quota = new UsageQuotaVO(
                tokens,
                limit,
                "—",
                properties.getUsage().getStorageLimitGb() + " GB",
                OffsetDateTime.now().withDayOfMonth(1).plusMonths(1)
                        .format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)
        );

        return new UsageStatsVO(
                range,
                spec.label(),
                kpis,
                trend,
                modelDistribution,
                List.<KbUsageVO>of(),
                memberRanking,
                quota
        );
    }

    private List<UsageTrendPointVO> trend(Long tenantId, OffsetDateTime start, int days) {
        Map<String, UsageTrendPointVO> indexed = new LinkedHashMap<>();
        jdbcTemplate.query("""
                SELECT to_char(created_at::date, 'YYYY-MM-DD') AS day,
                       count(*) AS calls,
                       coalesce(sum(input_tokens), 0) AS input_tokens,
                       coalesce(sum(output_tokens), 0) AS output_tokens
                FROM ai_usage_record
                WHERE tenant_id = ?
                  AND created_at >= ?
                GROUP BY created_at::date
                ORDER BY created_at::date
                """, rs -> {
            String day = rs.getString("day");
            indexed.put(day, new UsageTrendPointVO(
                    day,
                    day.substring(5),
                    rs.getLong("calls"),
                    rs.getLong("input_tokens"),
                    rs.getLong("output_tokens")
            ));
        }, tenantId, start);

        List<UsageTrendPointVO> result = new ArrayList<>();
        OffsetDateTime cursor = start;
        for (int i = 0; i < days; i++) {
            String key = cursor.format(DateTimeFormatter.ISO_LOCAL_DATE);
            result.add(indexed.getOrDefault(
                    key,
                    new UsageTrendPointVO(key, key.substring(5), 0, 0, 0)
            ));
            cursor = cursor.plusDays(1);
        }
        return result;
    }

    private List<ModelUsageVO> modelDistribution(
            Long tenantId,
            OffsetDateTime start,
            long totalCalls
    ) {
        List<ModelUsageVO> result = new ArrayList<>();
        jdbcTemplate.query("""
                SELECT model,
                       count(*) AS calls,
                       coalesce(sum(total_tokens), 0) AS tokens
                FROM ai_usage_record
                WHERE tenant_id = ?
                  AND created_at >= ?
                GROUP BY model
                ORDER BY calls DESC, model
                LIMIT 6
                """, rs -> {
            long calls = rs.getLong("calls");
            result.add(new ModelUsageVO(
                    rs.getString("model"),
                    providerOf(rs.getString("model")),
                    calls,
                    rs.getLong("tokens"),
                    totalCalls == 0 ? 0 : Math.round(calls * 10000.0 / totalCalls) / 100.0,
                    COLORS[result.size() % COLORS.length]
            ));
        }, tenantId, start);
        return result;
    }

    private List<MemberUsageVO> memberRanking(Long tenantId, OffsetDateTime start) {
        List<MemberUsageVO> result = new ArrayList<>();
        jdbcTemplate.query("""
                SELECT u.id AS user_id,
                       coalesce(u.display_name, u.username) AS name,
                       coalesce(d.name, '') AS department,
                       count(*) AS calls,
                       coalesce(sum(r.total_tokens), 0) AS tokens
                FROM ai_usage_record r
                JOIN sys_user u ON u.id = r.user_id
                LEFT JOIN sys_tenant_member m
                  ON m.user_id = u.id
                 AND m.tenant_id = r.tenant_id
                LEFT JOIN sys_department d
                  ON d.id = m.department_id
                 AND d.tenant_id = r.tenant_id
                WHERE r.tenant_id = ?
                  AND r.created_at >= ?
                  AND r.user_id IS NOT NULL
                GROUP BY u.id, u.display_name, u.username, d.name
                ORDER BY calls DESC, tokens DESC
                LIMIT 8
                """, rs -> {
            result.add(new MemberUsageVO(
                    String.valueOf(rs.getLong("user_id")),
                    rs.getString("name"),
                    rs.getString("department"),
                    initial(rs.getString("name")),
                    rs.getLong("calls"),
                    formatCompact(rs.getLong("tokens"))
            ));
        }, tenantId, start);
        return result;
    }

    private RangeSpec rangeSpec(String range) {
        String value = range == null ? "7d" : range;
        return switch (value) {
            case "7d" -> new RangeSpec("最近 7 天", 7,
                    OffsetDateTime.now().minusDays(6).withHour(0).withMinute(0)
                            .withSecond(0).withNano(0));
            case "30d" -> new RangeSpec("最近 30 天", 30,
                    OffsetDateTime.now().minusDays(29).withHour(0).withMinute(0)
                            .withSecond(0).withNano(0));
            case "month" -> new RangeSpec("本月", 30,
                    OffsetDateTime.now().withDayOfMonth(1).withHour(0).withMinute(0)
                            .withSecond(0).withNano(0));
            case "quarter" -> new RangeSpec("本季度", 90,
                    OffsetDateTime.now().minusDays(89).withHour(0).withMinute(0)
                            .withSecond(0).withNano(0));
            default -> throw new BusinessException(ErrorCode.BAD_REQUEST, "不支持的统计范围");
        };
    }

    private String providerOf(String model) {
        if (model == null) {
            return "unknown";
        }
        if (model.startsWith("local")) {
            return "local";
        }
        return "openai-compatible";
    }

    private String initial(String name) {
        return name == null || name.isBlank() ? "?" : name.substring(0, 1);
    }

    private String formatCompact(long value) {
        if (value >= 1_000_000) {
            return String.format("%.1fM", value / 1_000_000.0);
        }
        if (value >= 1_000) {
            return String.format("%.1fK", value / 1_000.0);
        }
        return String.valueOf(value);
    }

    private record RangeSpec(String label, int days, OffsetDateTime start) {
    }
}
