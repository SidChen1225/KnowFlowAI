package com.knowflow.settings;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ApiKeyAuthIntegrationTest {

    private static final String TENANT_HEADER = "X-Tenant-Id";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @AfterEach
    void cleanup() {
        jdbcTemplate.update("""
                DELETE FROM sys_refresh_token
                WHERE user_id IN (SELECT id FROM sys_user WHERE username LIKE 'p7key_%')
                """);
        jdbcTemplate.update("""
                DELETE FROM sys_tenant
                WHERE owner_user_id IN (SELECT id FROM sys_user WHERE username LIKE 'p7key_%')
                """);
        jdbcTemplate.update("DELETE FROM sys_user WHERE username LIKE 'p7key_%'");
    }

    @Test
    void apiKeyAuthenticatesWithoutTenantHeaderAndCountsUsage() throws Exception {
        JsonNode owner = register();
        long tenantId = owner.path("workspaces").path(0).path("id").asLong();
        String jwt = owner.path("accessToken").asText();
        Created key = createKey(jwt, tenantId, "Data Plane", null);

        MvcResult kbs = mockMvc.perform(get("/api/v1/knowledge-bases")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + key.secret))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(kbs.getResponse().getContentAsString()).contains("\"code\":200");

        MvcResult chat = mockMvc.perform(post("/api/v1/chat/stream")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + key.secret)
                        .accept(MediaType.TEXT_EVENT_STREAM)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "question", "API Key 外部问答测试"
                        ))))
                .andExpect(request().asyncStarted())
                .andReturn();
        MvcResult completed = mockMvc.perform(asyncDispatch(chat))
                .andExpect(status().isOk())
                .andReturn();
        String sse = completed.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(sse).contains("event: done");

        mockMvc.perform(get("/api/v1/settings/api-keys")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + jwt)
                        .header(TENANT_HEADER, tenantId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].callCount").value(2))
                .andExpect(jsonPath("$.data[0].lastUsedAt").isNotEmpty());
    }

    @Test
    void invalidExpiredRevokedAndSpoofedTenantAreRejected() throws Exception {
        JsonNode owner = register();
        long tenantId = owner.path("workspaces").path(0).path("id").asLong();
        String jwt = owner.path("accessToken").asText();

        mockMvc.perform(get("/api/v1/knowledge-bases")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer kf_invalid"))
                .andExpect(status().isUnauthorized());

        Created expiring = createKey(jwt, tenantId, "Expiring", null);
        jdbcTemplate.update(
                "UPDATE tenant_api_key SET expires_at = now() - interval '1 minute' WHERE id = ?",
                expiring.id
        );
        mockMvc.perform(get("/api/v1/knowledge-bases")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + expiring.secret))
                .andExpect(status().isUnauthorized());

        Created revoked = createKey(jwt, tenantId, "Revoked", null);
        mockMvc.perform(delete("/api/v1/settings/api-keys/" + revoked.id)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + jwt)
                        .header(TENANT_HEADER, tenantId))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/knowledge-bases")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + revoked.secret))
                .andExpect(status().isUnauthorized());

        Created valid = createKey(jwt, tenantId, "Tenant Scoped", null);
        mockMvc.perform(get("/api/v1/knowledge-bases")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + valid.secret)
                        .header(TENANT_HEADER, tenantId + 1))
                .andExpect(status().isForbidden());
    }

    @Test
    void expiresAtIsValidatedAndExpiredKeyIsReported() throws Exception {
        JsonNode owner = register();
        long tenantId = owner.path("workspaces").path(0).path("id").asLong();
        String jwt = owner.path("accessToken").asText();

        mockMvc.perform(post("/api/v1/settings/api-keys")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + jwt)
                        .header(TENANT_HEADER, tenantId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Past Key",
                                "expiresAt", "2020-01-01T00:00:00+08:00"
                        ))))
                .andExpect(status().isBadRequest());

        Created expiring = createKeyWithExpiry(
                jwt, tenantId, "Future Key",
                java.time.OffsetDateTime.now().plusDays(1).toString()
        );
        mockMvc.perform(get("/api/v1/settings/api-keys")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + jwt)
                        .header(TENANT_HEADER, tenantId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].status").value("ACTIVE"))
                .andExpect(jsonPath("$.data[0].expiresAt").isNotEmpty());

        jdbcTemplate.update(
                "UPDATE tenant_api_key SET expires_at = now() - interval '1 minute' WHERE id = ?",
                expiring.id
        );
        mockMvc.perform(get("/api/v1/knowledge-bases")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + expiring.secret))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/v1/settings/api-keys")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + jwt)
                        .header(TENANT_HEADER, tenantId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].status").value("EXPIRED"));
    }

    @Test
    void creationRequiresExplicitKnownAndNonEmptyScopes() throws Exception {
        JsonNode owner = register();
        long tenantId = owner.path("workspaces").path(0).path("id").asLong();
        String jwt = owner.path("accessToken").asText();

        createKey(jwt, tenantId, "Chat Only", java.util.List.of("chat:use"));
        createKey(jwt, tenantId, "Knowledge Only", java.util.List.of("knowledge:read"));
        createKey(jwt, tenantId, "Both", java.util.List.of("chat:use", "knowledge:read"));

        assertCreateKeyStatus(jwt, tenantId, "Empty", java.util.List.of(), 400);
        assertCreateKeyStatus(jwt, tenantId, "Unknown", java.util.List.of("chat:use", "admin:all"), 400);
        assertCreateKeyStatus(jwt, tenantId, "Missing", null, 400);

        MvcResult duplicate = mockMvc.perform(post("/api/v1/settings/api-keys")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + jwt)
                        .header(TENANT_HEADER, tenantId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Duplicate",
                                "scopes", java.util.List.of("chat:use", "chat:use", "knowledge:read")
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.scopes.length()").value(2))
                .andReturn();
        assertThat(objectMapper.readTree(duplicate.getResponse().getContentAsString())
                .path("data").path("scopes").toString())
                .isEqualTo("[\"chat:use\",\"knowledge:read\"]");
    }

    @Test
    void chatAndKnowledgeScopesAreEnforcedIndependently() throws Exception {
        JsonNode owner = register();
        long tenantId = owner.path("workspaces").path(0).path("id").asLong();
        String jwt = owner.path("accessToken").asText();
        Created chatOnly = createKey(jwt, tenantId, "Chat Scope", java.util.List.of("chat:use"));
        Created knowledgeOnly = createKey(
                jwt, tenantId, "Knowledge Scope", java.util.List.of("knowledge:read")
        );

        mockMvc.perform(get("/api/v1/knowledge-bases")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + chatOnly.secret))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/chat/stream")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + chatOnly.secret)
                        .accept(MediaType.TEXT_EVENT_STREAM)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("question", "chat-only"))))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/knowledge-bases")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + knowledgeOnly.secret))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/chat/stream")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + knowledgeOnly.secret)
                        .accept(MediaType.TEXT_EVENT_STREAM)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("question", "knowledge-only"))))
                .andExpect(status().isForbidden());
    }

    @Test
    void storedInvalidScopesFailClosedAtAuthentication() throws Exception {
        JsonNode owner = register();
        long tenantId = owner.path("workspaces").path(0).path("id").asLong();
        String jwt = owner.path("accessToken").asText();
        Created key = createKey(jwt, tenantId, "Mutable Scopes", null);

        for (String invalid : java.util.List.of("", "   ", "unknown", "chat:use,unknown", "chat:use,")) {
            jdbcTemplate.update(
                    "UPDATE tenant_api_key SET scopes = ? WHERE id = ?",
                    invalid, key.id
            );
            mockMvc.perform(get("/api/v1/knowledge-bases")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + key.secret))
                    .andExpect(status().isUnauthorized());
        }
    }

    @Test
    void apiKeyScopeIsEnforcedAndManagementPathsAreDenied() throws Exception {
        JsonNode owner = register();
        long tenantId = owner.path("workspaces").path(0).path("id").asLong();
        String jwt = owner.path("accessToken").asText();
        Created readOnly = createKey(jwt, tenantId, "Read Only", java.util.List.of("knowledge:read"));

        mockMvc.perform(get("/api/v1/knowledge-bases")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + readOnly.secret))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/chat/stream")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + readOnly.secret)
                        .accept(MediaType.TEXT_EVENT_STREAM)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "question", "scope should fail"
                        ))))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/v1/settings/models")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + readOnly.secret))
                .andExpect(status().isForbidden());
    }

    private void assertCreateKeyStatus(
            String jwt,
            long tenantId,
            String name,
            java.util.List<String> scopes,
            int expectedStatus
    ) throws Exception {
        java.util.Map<String, Object> body = new java.util.HashMap<>();
        body.put("name", name);
        if (scopes != null) {
            body.put("scopes", scopes);
        }
        mockMvc.perform(post("/api/v1/settings/api-keys")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + jwt)
                        .header(TENANT_HEADER, tenantId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().is(expectedStatus));
    }

    private Created createKey(String jwt, long tenantId, String name, java.util.List<String> scopes)
            throws Exception {
        java.util.List<String> effectiveScopes = scopes == null
                ? java.util.List.of("chat:use", "knowledge:read")
                : scopes;
        Map<String, Object> body = Map.of("name", name, "scopes", effectiveScopes);
        MvcResult result = mockMvc.perform(post("/api/v1/settings/api-keys")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + jwt)
                        .header(TENANT_HEADER, tenantId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.secret").value(
                        org.hamcrest.Matchers.startsWith("kf_")))
                .andReturn();
        JsonNode data = objectMapper.readTree(result.getResponse().getContentAsString())
                .path("data");
        return new Created(
                data.path("id").asLong(),
                data.path("secret").asText()
        );
    }

    private Created createKeyWithExpiry(
            String jwt,
            long tenantId,
            String name,
            String expiresAt
    ) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/settings/api-keys")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + jwt)
                        .header(TENANT_HEADER, tenantId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", name,
                                "expiresAt", expiresAt,
                                "scopes", java.util.List.of("chat:use", "knowledge:read")
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode data = objectMapper.readTree(result.getResponse().getContentAsString())
                .path("data");
        return new Created(
                data.path("id").asLong(),
                data.path("secret").asText()
        );
    }

    private JsonNode register() throws Exception {
        String username = "p7key_" + UUID.randomUUID().toString().substring(0, 8);
        String email = username + "@example.com";
        MvcResult result = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "username", username,
                                "email", email,
                                "password", "Test123456"
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).path("data");
    }

    private record Created(long id, String secret) {
    }
}
