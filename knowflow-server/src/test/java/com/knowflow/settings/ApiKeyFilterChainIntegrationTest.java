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

import java.util.Map;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Exercises the real Security filter chain, not a standalone filter unit.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ApiKeyFilterChainIntegrationTest {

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
                WHERE user_id IN (SELECT id FROM sys_user WHERE username LIKE 'p71chain_%')
                """);
        jdbcTemplate.update("""
                DELETE FROM sys_tenant
                WHERE owner_user_id IN (SELECT id FROM sys_user WHERE username LIKE 'p71chain_%')
                """);
        jdbcTemplate.update("DELETE FROM sys_user WHERE username LIKE 'p71chain_%'");
    }

    @Test
    void apiKeyWorksWithoutTenantHeaderAndStrictlyRejectsSpoofedTenant() throws Exception {
        JsonNode owner = register();
        long tenantId = owner.path("workspaces").path(0).path("id").asLong();
        String jwt = owner.path("accessToken").asText();
        String key = createKey(jwt, tenantId);

        mockMvc.perform(get("/api/v1/knowledge-bases")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + key))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/knowledge-bases")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + key)
                        .header(TENANT_HEADER, tenantId))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/knowledge-bases")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + key)
                        .header(TENANT_HEADER, tenantId + 100))
                .andExpect(status().isForbidden());
    }

    @Test
    void apiKeyCannotReachManagementOrInheritJwtManagementRole() throws Exception {
        JsonNode owner = register();
        long tenantId = owner.path("workspaces").path(0).path("id").asLong();
        String jwt = owner.path("accessToken").asText();
        String key = createKey(jwt, tenantId);

        mockMvc.perform(get("/api/v1/settings/models")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + key))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/v1/tenants")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + key))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/v1/settings/models")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + jwt)
                        .header(TENANT_HEADER, tenantId))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/knowledge-bases")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer kf_invalid"))
                .andExpect(status().isUnauthorized());
    }

    private String createKey(String jwt, long tenantId) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/settings/api-keys")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + jwt)
                        .header(TENANT_HEADER, tenantId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Filter Chain Key",
                                "scopes", java.util.List.of("chat:use", "knowledge:read")
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString())
                .path("data").path("secret").asText();
    }

    private JsonNode register() throws Exception {
        String username = "p71chain_" + UUID.randomUUID().toString().substring(0, 8);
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
}
