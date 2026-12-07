package com.knowflow.settings.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.knowflow.common.config.KnowFlowProperties;
import com.knowflow.tenant.context.TenantContextHolder;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Resolves the current tenant's RAG parameters using the trusted TenantContext.
 * Invalid or missing values fall back to deployment defaults.
 */
@Service
@RequiredArgsConstructor
public class TenantModelConfigService {

    private static final String MODELS = "models";

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;
    private final KnowFlowProperties properties;

    public TenantModelConfig current() {
        return forTenant(TenantContextHolder.require().tenantId());
    }

    /**
     * Worker-safe variant. The tenant id must come from a server-side task/document
     * row, never from request input.
     */
    public TenantModelConfig forTenant(Long tenantId) {
        JsonNode stored = read(tenantId);
        int topK = clamp(
                stored.path("topK").asInt(properties.getChat().getTopK()),
                1, 20
        );
        int chunkSize = clamp(stored.path("chunkSize").asInt(512), 128, 2048);
        int chunkOverlap = stored.path("chunkOverlap").asInt(64);
        if (chunkOverlap < 0 || chunkOverlap >= chunkSize) {
            chunkOverlap = Math.min(64, chunkSize - 1);
        }
        double rerankThreshold = stored.path("rerankScoreThreshold").asDouble(
                properties.getRerank().getScoreThreshold()
        );
        if (rerankThreshold < 0 || rerankThreshold > 1) {
            rerankThreshold = properties.getRerank().getScoreThreshold();
        }
        // Settings API validation handles new input. Historical JSON may still
        // contain invalid values, so every read falls back to deployment defaults.
        double llmTemperature = stored.path("llmTemperature").asDouble(
                properties.getChat().getTemperature()
        );
        if (llmTemperature < 0 || llmTemperature > 2) {
            llmTemperature = properties.getChat().getTemperature();
        }
        int llmMaxTokens = stored.path("llmMaxTokens").asInt(
                properties.getChat().getMaxTokens()
        );
        if (llmMaxTokens < 1 || llmMaxTokens > 32_768) {
            llmMaxTokens = properties.getChat().getMaxTokens();
        }
        return new TenantModelConfig(
                topK, chunkSize, chunkOverlap, rerankThreshold,
                llmTemperature, llmMaxTokens
        );
    }

    private JsonNode read(Long tenantId) {
        var values = jdbcTemplate.query(
                """
                SELECT setting_value::text
                FROM tenant_setting
                WHERE tenant_id = ?
                  AND setting_key = ?
                """,
                (rs, rowNum) -> rs.getString(1),
                tenantId, MODELS
        );
        if (values.isEmpty()) {
            return objectMapper.createObjectNode();
        }
        try {
            return objectMapper.readTree(values.getFirst());
        } catch (Exception ex) {
            return objectMapper.createObjectNode();
        }
    }

    private int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    public record TenantModelConfig(
            int topK,
            int chunkSize,
            int chunkOverlap,
            double rerankScoreThreshold,
            double llmTemperature,
            int llmMaxTokens
    ) {
    }
}
