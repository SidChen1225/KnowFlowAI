package com.knowflow.settings.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.knowflow.auth.service.TokenHashService;
import com.knowflow.chat.provider.ChatProvider;
import com.knowflow.common.config.KnowFlowProperties;
import com.knowflow.common.exception.BusinessException;
import com.knowflow.common.exception.ErrorCode;
import com.knowflow.embedding.EmbeddingProvider;
import com.knowflow.rerank.RerankProvider;
import com.knowflow.settings.dto.ModelSettingsRequest;
import com.knowflow.settings.entity.TenantApiKey;
import com.knowflow.settings.enums.ApiKeyScope;
import com.knowflow.settings.mapper.TenantApiKeyMapper;
import com.knowflow.settings.vo.ApiKeyVO;
import com.knowflow.settings.vo.CreatedApiKeyVO;
import com.knowflow.settings.vo.ModelSettingsVO;
import com.knowflow.settings.vo.NotificationSettingsVO;
import com.knowflow.tenant.context.TenantContext;
import com.knowflow.tenant.context.TenantContextHolder;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;

@Service
@RequiredArgsConstructor
public class SettingsService {

    private static final String MODELS = "models";
    private static final String NOTIFICATIONS = "notifications";

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;
    private final TenantApiKeyMapper apiKeyMapper;
    private final TokenHashService tokenHashService;
    private final KnowFlowProperties properties;
    private final ChatProvider chatProvider;
    private final RerankProvider rerankProvider;
    private final EmbeddingProvider embeddingProvider;

    @PreAuthorize("hasAuthority('chat:use')")
    public ModelSettingsVO getModels() {
        TenantContext context = TenantContextHolder.require();
        JsonNode stored = readJson(context.tenantId(), MODELS);
        return modelSettings(stored);
    }

    @PreAuthorize("hasAnyAuthority('ROLE_OWNER','ROLE_ADMIN')")
    @Transactional(rollbackFor = Exception.class)
    public ModelSettingsVO updateModels(ModelSettingsRequest request) {
        if (request.chunkOverlap() >= request.chunkSize()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "chunkOverlap 必须小于 chunkSize");
        }
        TenantContext context = TenantContextHolder.require();
        var data = objectMapper.createObjectNode();
        data.put("llmModel", request.llmModel());
        data.put("llmEndpoint", request.llmEndpoint());
        data.put("llmTemperature", request.llmTemperature());
        data.put("llmMaxTokens", request.llmMaxTokens());
        data.put("rerankEnabled", request.rerankEnabled());
        data.put("rerankModel", request.rerankModel());
        data.put("rerankScoreThreshold", request.rerankScoreThreshold());
        data.put("topK", request.topK());
        data.put("chunkSize", request.chunkSize());
        data.put("chunkOverlap", request.chunkOverlap());
        data.put("updatedAt", OffsetDateTime.now().toString());
        writeJson(context.tenantId(), MODELS, data);
        return modelSettings(data);
    }

    @PreAuthorize("hasAuthority('chat:use')")
    public NotificationSettingsVO getNotifications() {
        TenantContext context = TenantContextHolder.require();
        JsonNode stored = readJson(context.tenantId(), NOTIFICATIONS);
        return new NotificationSettingsVO(
                stored.path("pipelineFailure").asBoolean(true),
                stored.path("securityAlert").asBoolean(true),
                stored.path("weeklyDigest").asBoolean(false),
                stored.path("productUpdate").asBoolean(true)
        );
    }

    @PreAuthorize("hasAnyAuthority('ROLE_OWNER','ROLE_ADMIN')")
    @Transactional(rollbackFor = Exception.class)
    public NotificationSettingsVO updateNotifications(NotificationSettingsVO request) {
        TenantContext context = TenantContextHolder.require();
        var data = objectMapper.createObjectNode();
        data.put("pipelineFailure", request.pipelineFailure());
        data.put("securityAlert", request.securityAlert());
        data.put("weeklyDigest", request.weeklyDigest());
        data.put("productUpdate", request.productUpdate());
        writeJson(context.tenantId(), NOTIFICATIONS, data);
        return request;
    }

    @PreAuthorize("hasAnyAuthority('ROLE_OWNER','ROLE_ADMIN')")
    public List<ApiKeyVO> listApiKeys() {
        TenantContext context = TenantContextHolder.require();
        return apiKeyMapper.selectByTenant(context.tenantId()).stream()
                .map(key -> new ApiKeyVO(
                        key.getId(),
                        key.getName(),
                        key.getKeyPrefix(),
                        key.getKeyPrefix() + "••••••••",
                        ApiKeyScope.parseStored(key.getScopes()),
                        key.getCallCount() == null ? 0 : key.getCallCount(),
                        key.getCreatedAt(),
                        key.getLastUsedAt(),
                        key.getExpiresAt(),
                        apiKeyStatus(key)
                ))
                .toList();
    }

    @PreAuthorize("hasAnyAuthority('ROLE_OWNER','ROLE_ADMIN')")
    @Transactional(rollbackFor = Exception.class)
    public CreatedApiKeyVO createApiKey(
            String name,
            List<String> requestedScopes,
            OffsetDateTime expiresAt
    ) {
        TenantContext context = TenantContextHolder.require();
        if (expiresAt != null && !expiresAt.isAfter(OffsetDateTime.now())) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "过期时间必须晚于当前时间");
        }
        List<String> scopes;
        try {
            scopes = ApiKeyScope.normalize(requestedScopes);
        } catch (IllegalArgumentException ex) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, ex.getMessage());
        }
        String secret = "kf_" + tokenHashService.generateOpaqueToken();
        String prefix = secret.substring(0, 12);
        TenantApiKey key = new TenantApiKey();
        key.setTenantId(context.tenantId());
        key.setName(name.trim());
        key.setKeyPrefix(prefix);
        key.setKeyHash(tokenHashService.sha256Hex(secret));
        key.setScopes(String.join(",", scopes));
        key.setCallCount(0L);
        key.setExpiresAt(expiresAt);
        key.setCreatedBy(context.userId());
        apiKeyMapper.insert(key);
        return new CreatedApiKeyVO(
                key.getId(),
                key.getName(),
                prefix,
                secret,
                scopes,
                key.getExpiresAt(),
                String.valueOf(key.getCreatedAt())
        );
    }

    public CreatedApiKeyVO createApiKey(String name, List<String> requestedScopes) {
        return createApiKey(name, requestedScopes, null);
    }

    public CreatedApiKeyVO createApiKey(String name) {
        return createApiKey(name, null, null);
    }

    private String apiKeyStatus(TenantApiKey key) {
        if (key.getRevokedAt() != null) {
            return "REVOKED";
        }
        if (key.getExpiresAt() != null && !key.getExpiresAt().isAfter(OffsetDateTime.now())) {
            return "EXPIRED";
        }
        return "ACTIVE";
    }

    @PreAuthorize("hasAnyAuthority('ROLE_OWNER','ROLE_ADMIN')")
    @Transactional(rollbackFor = Exception.class)
    public void revokeApiKey(Long id) {
        TenantContext context = TenantContextHolder.require();
        if (apiKeyMapper.selectByIdAndTenant(id, context.tenantId()) == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "API Key 不存在");
        }
        apiKeyMapper.revoke(id, context.tenantId());
    }

    private ModelSettingsVO modelSettings(JsonNode stored) {
        return new ModelSettingsVO(
                stored.path("llmModel").asText(chatProvider.model()),
                stored.path("llmEndpoint").asText(properties.getChat().getBaseUrl()),
                stored.path("llmTemperature").asDouble(properties.getChat().getTemperature()),
                stored.path("llmMaxTokens").asInt(properties.getChat().getMaxTokens()),
                List.of(new ModelSettingsVO.ModelOptionVO(
                        chatProvider.model(),
                        chatProvider.model(),
                        chatProvider.local() ? "local" : "openai-compatible",
                        "配置上下文",
                        "Chat provider",
                        null,
                        true
                )),
                stored.path("rerankEnabled").asBoolean(true),
                stored.path("rerankModel").asText(rerankProvider.model()),
                stored.path("rerankScoreThreshold").asDouble(
                        properties.getRerank().getScoreThreshold()
                ),
                List.of(new ModelSettingsVO.ModelOptionVO(
                        rerankProvider.model(),
                        rerankProvider.model(),
                        rerankProvider.local() ? "local" : "openai-compatible",
                        "",
                        "Rerank provider",
                        null,
                        true
                )),
                List.of(new ModelSettingsVO.ModelOptionVO(
                        embeddingProvider.model(),
                        embeddingProvider.model(),
                        embeddingProvider.model().startsWith("local") ? "local" : "openai-compatible",
                        "",
                        "Embedding provider",
                        embeddingProvider.dimension(),
                        true
                )),
                stored.path("topK").asInt(properties.getChat().getTopK()),
                stored.path("chunkSize").asInt(512),
                stored.path("chunkOverlap").asInt(64),
                stored.path("updatedAt").asText("")
        );
    }

    private JsonNode readJson(Long tenantId, String key) {
        List<String> values = jdbcTemplate.query(
                """
                SELECT setting_value::text
                FROM tenant_setting
                WHERE tenant_id = ?
                  AND setting_key = ?
                """,
                (rs, rowNum) -> rs.getString(1),
                tenantId, key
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

    private void writeJson(Long tenantId, String key, JsonNode value) {
        try {
            jdbcTemplate.update("""
                    INSERT INTO tenant_setting (tenant_id, setting_key, setting_value)
                    VALUES (?, ?, CAST(? AS jsonb))
                    ON CONFLICT (tenant_id, setting_key)
                    DO UPDATE SET setting_value = EXCLUDED.setting_value,
                                  updated_at = now()
                    """, tenantId, key, objectMapper.writeValueAsString(value));
        } catch (Exception ex) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "设置保存失败", ex);
        }
    }
}
