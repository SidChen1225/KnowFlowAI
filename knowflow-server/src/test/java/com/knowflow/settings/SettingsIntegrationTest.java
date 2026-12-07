package com.knowflow.settings;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.knowflow.tenant.entity.SysTenantMember;
import com.knowflow.tenant.enums.MemberStatus;
import com.knowflow.tenant.enums.TenantRole;
import com.knowflow.tenant.mapper.SysTenantMemberMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class SettingsIntegrationTest {

    private static final String TENANT_HEADER = "X-Tenant-Id";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private SysTenantMemberMapper memberMapper;

    @Test
    void ownerCanUpdateModelsNotificationsAndApiKeys() throws Exception {
        JsonNode owner = register("Acme Knowledge", "Acme Owner");
        long tenantId = owner.path("workspaces").path(0).path("id").asLong();
        String access = owner.path("accessToken").asText();
        assertThat(owner.path("userInfo").path("displayName").asText())
                .isEqualTo("Acme Owner");
        assertThat(owner.path("workspaces").path(0).path("name").asText())
                .isEqualTo("Acme Knowledge");
        assertThat(owner.path("workspaces").path(0).path("role").asText())
                .isEqualTo("OWNER");

        mockMvc.perform(get("/api/v1/auth/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + access)
                        .header(TENANT_HEADER, tenantId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.currentRole").value("OWNER"));

        mockMvc.perform(get("/api/v1/settings/models")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + access)
                        .header(TENANT_HEADER, tenantId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.llmModel").exists())
                .andExpect(jsonPath("$.data.llmOptions").isArray());

        mockMvc.perform(put("/api/v1/settings/models")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + access)
                        .header(TENANT_HEADER, tenantId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "llmModel", "local-extractive",
                                "llmEndpoint", "",
                                "llmTemperature", 0.2,
                                "llmMaxTokens", 1024,
                                "rerankEnabled", true,
                                "rerankModel", "local-lexical",
                                "rerankScoreThreshold", 0.1,
                                "topK", 5,
                                "chunkSize", 512,
                                "chunkOverlap", 64
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.topK").value(5));

        mockMvc.perform(get("/api/v1/settings/notifications")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + access)
                        .header(TENANT_HEADER, tenantId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.pipelineFailure").value(true));

        MvcResult created = mockMvc.perform(post("/api/v1/settings/api-keys")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + access)
                        .header(TENANT_HEADER, tenantId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "CI Key",
                                "scopes", java.util.List.of("chat:use", "knowledge:read")
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.secret").value(
                        org.hamcrest.Matchers.startsWith("kf_")
                ))
                .andReturn();
        long keyId = objectMapper.readTree(created.getResponse().getContentAsString())
                .path("data").path("id").asLong();

        mockMvc.perform(get("/api/v1/settings/api-keys")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + access)
                        .header(TENANT_HEADER, tenantId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].secret").doesNotExist());

        mockMvc.perform(delete("/api/v1/settings/api-keys/" + keyId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + access)
                        .header(TENANT_HEADER, tenantId))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/settings/api-keys")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + access)
                        .header(TENANT_HEADER, tenantId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].status").value("REVOKED"));

        mockMvc.perform(get("/api/v1/dashboard/stats")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + access)
                        .header(TENANT_HEADER, tenantId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.trend.length()").value(7))
                .andExpect(jsonPath("$.data.activeLlmModel").exists());
    }

    @Test
    void memberCanReadModelsButCannotChangeSettings() throws Exception {
        JsonNode owner = register("Member Tenant", "Owner");
        JsonNode member = register("Member Tenant 2", "Member");
        long tenantId = owner.path("workspaces").path(0).path("id").asLong();
        addMember(tenantId, member.path("userInfo").path("id").asLong());
        String memberAccess = member.path("accessToken").asText();

        mockMvc.perform(get("/api/v1/settings/models")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + memberAccess)
                        .header(TENANT_HEADER, tenantId))
                .andExpect(status().isOk());

        mockMvc.perform(put("/api/v1/settings/models")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + memberAccess)
                        .header(TENANT_HEADER, tenantId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "llmModel", "local-extractive",
                                "llmTemperature", 0.2,
                                "llmMaxTokens", 1024,
                                "rerankEnabled", false,
                                "rerankModel", "local-lexical",
                                "rerankScoreThreshold", 0.0,
                                "topK", 5,
                                "chunkSize", 512,
                                "chunkOverlap", 64
                        ))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));

        mockMvc.perform(get("/api/v1/settings/api-keys")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + memberAccess)
                        .header(TENANT_HEADER, tenantId))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));
    }

    private void addMember(long tenantId, long userId) {
        SysTenantMember member = new SysTenantMember();
        member.setTenantId(tenantId);
        member.setUserId(userId);
        member.setRole(TenantRole.MEMBER);
        member.setStatus(MemberStatus.ACTIVE);
        member.setJoinedAt(OffsetDateTime.now());
        memberMapper.insert(member);
    }

    private JsonNode register(String companyName, String displayName) throws Exception {
        String username = "set_" + UUID.randomUUID().toString().substring(0, 8);
        String email = username + "@example.com";
        MvcResult result = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "username", username,
                                "email", email,
                                "password", "Test123456",
                                "companyName", companyName,
                                "displayName", displayName
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).path("data");
    }
}
