package com.knowflow.application;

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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class ApplicationIntegrationTest {

    private static final String TENANT_HEADER = "X-Tenant-Id";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private SysTenantMemberMapper memberMapper;

    @Test
    void ownerManagesApplicationAndMemberOnlySeesPublished() throws Exception {
        JsonNode owner = register();
        JsonNode member = register();
        long tenantId = owner.path("workspaces").path(0).path("id").asLong();
        addMember(tenantId, member.path("userInfo").path("id").asLong());
        long kbId = createKb(owner, tenantId);

        long appId = createApplication(owner, tenantId, kbId, "Support Bot");

        mockMvc.perform(post("/api/v1/applications")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer "
                                + owner.path("accessToken").asText())
                        .header(TENANT_HEADER, tenantId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(appBody(kbId, "Support Bot"))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(409));

        mockMvc.perform(patch("/api/v1/applications/" + appId + "/publish")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer "
                                + owner.path("accessToken").asText())
                        .header(TENANT_HEADER, tenantId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.published").value(true));

        mockMvc.perform(get("/api/v1/applications")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer "
                                + member.path("accessToken").asText())
                        .header(TENANT_HEADER, tenantId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].name").value("Support Bot"));

        mockMvc.perform(post("/api/v1/applications")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer "
                                + member.path("accessToken").asText())
                        .header(TENANT_HEADER, tenantId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(appBody(kbId, "Member App"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));

        mockMvc.perform(delete("/api/v1/applications/" + appId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer "
                                + owner.path("accessToken").asText())
                        .header(TENANT_HEADER, tenantId))
                .andExpect(status().isOk());
    }

    @Test
    void applicationWithoutKnowledgeBaseCannotBePublished() throws Exception {
        JsonNode owner = register();
        long tenantId = owner.path("workspaces").path(0).path("id").asLong();

        MvcResult result = mockMvc.perform(post("/api/v1/applications")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer "
                                + owner.path("accessToken").asText())
                        .header(TENANT_HEADER, tenantId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(appBody(null, "Empty App"))))
                .andExpect(status().isOk())
                .andReturn();
        long appId = objectMapper.readTree(result.getResponse().getContentAsString())
                .path("data").path("id").asLong();

        mockMvc.perform(patch("/api/v1/applications/" + appId + "/publish")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer "
                                + owner.path("accessToken").asText())
                        .header(TENANT_HEADER, tenantId))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(409));
    }

    private long createApplication(
            JsonNode owner,
            long tenantId,
            long kbId,
            String name
    ) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/applications")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer "
                                + owner.path("accessToken").asText())
                        .header(TENANT_HEADER, tenantId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(appBody(kbId, name))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString())
                .path("data").path("id").asLong();
    }

    private Map<String, Object> appBody(Long kbId, String name) {
        Map<String, Object> body = new HashMap<>();
        body.put("name", name);
        body.put("type", "CUSTOMER_SUPPORT");
        body.put("description", "test app");
        body.put("systemPrompt", "You are a support assistant.");
        body.put("llmModel", "local-extractive");
        body.put("rerankModel", "local-lexical");
        body.put("knowledgeBaseIds", kbId == null ? List.of() : List.of(kbId));
        return body;
    }

    private long createKb(JsonNode owner, long tenantId) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/knowledge-bases")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer "
                                + owner.path("accessToken").asText())
                        .header(TENANT_HEADER, tenantId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Application KB",
                                "visibility", "ALL"
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString())
                .path("data").path("id").asLong();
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

    private JsonNode register() throws Exception {
        String username = "app_" + UUID.randomUUID().toString().substring(0, 8);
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
