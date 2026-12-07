package com.knowflow.chat;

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
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.util.FileSystemUtils;
import com.knowflow.tenant.entity.SysTenantMember;
import com.knowflow.tenant.enums.MemberStatus;
import com.knowflow.tenant.enums.TenantRole;
import com.knowflow.tenant.mapper.SysTenantMemberMapper;

import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ChatIntegrationTest {

    private static final String TENANT_HEADER = "X-Tenant-Id";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private SysTenantMemberMapper memberMapper;

    @AfterEach
    void cleanup() {
        jdbcTemplate.update("""
                DELETE FROM sys_refresh_token
                WHERE user_id IN (SELECT id FROM sys_user WHERE username LIKE 'p4_%')
                """);
        jdbcTemplate.update("""
                DELETE FROM sys_tenant
                WHERE owner_user_id IN (SELECT id FROM sys_user WHERE username LIKE 'p4_%')
                """);
        jdbcTemplate.update("DELETE FROM sys_user WHERE username LIKE 'p4_%'");
        FileSystemUtils.deleteRecursively(Path.of("target/test-uploads").toFile());
    }

    @Test
    void streamAnswersWithCitationsAndPersistsConversation() throws Exception {
        JsonNode owner = register();
        long tenantId = owner.path("workspaces").path(0).path("id").asLong();
        long kbId = createKb(owner, tenantId);
        long documentId = uploadAndWait(owner, tenantId, kbId);

        MvcResult initial = mockMvc.perform(post("/api/v1/chat/stream")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer "
                                + owner.path("accessToken").asText())
                        .header(TENANT_HEADER, tenantId)
                        .accept(MediaType.TEXT_EVENT_STREAM)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "question", "退款政策是什么？",
                                "kbIds", java.util.List.of(kbId),
                                "rerankEnabled", false
                        ))))
                .andExpect(request().asyncStarted())
                .andReturn();

        MvcResult completed = mockMvc.perform(asyncDispatch(initial))
                .andExpect(status().isOk())
                .andReturn();
        String sse = completed.getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(sse).contains("event: meta");
        assertThat(sse).contains("event: citations");
        assertThat(sse).contains("event: token");
        assertThat(sse).contains("event: done");
        assertThat(sse).contains("\"isMock\":true");

        Long conversationId = jdbcTemplate.queryForObject("""
                SELECT id FROM chat_conversation
                WHERE tenant_id = ? AND user_id = ?
                """, Long.class, tenantId, owner.path("userInfo").path("id").asLong());
        Long messages = jdbcTemplate.queryForObject("""
                SELECT count(*) FROM chat_message WHERE conversation_id = ?
                """, Long.class, conversationId);
        Long sources = jdbcTemplate.queryForObject("""
                SELECT count(*) FROM chat_source WHERE tenant_id = ?
                """, Long.class, tenantId);
        assertThat(messages).isEqualTo(2);
        assertThat(sources).isPositive();

        mockMvc.perform(get("/api/v1/chat/conversations/" + conversationId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer "
                                + owner.path("accessToken").asText())
                        .header(TENANT_HEADER, tenantId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.messages.length()").value(2))
                .andExpect(jsonPath("$.data.messages[1].citations").isArray());

        mockMvc.perform(get("/api/v1/chat/conversations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer "
                                + owner.path("accessToken").asText())
                        .header(TENANT_HEADER, tenantId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1));

        mockMvc.perform(get("/api/v1/usage/stats")
                        .param("range", "7d")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer "
                                + owner.path("accessToken").asText())
                        .header(TENANT_HEADER, tenantId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.kpis").isArray())
                .andExpect(jsonPath("$.data.trend.length()").value(7))
                .andExpect(jsonPath("$.data.modelDistribution").isArray())
                .andExpect(jsonPath("$.data.kbRanking").isEmpty());

        assertThat(documentId).isPositive();
    }

    @Test
    void applicationBindingEnablesPromptAndRerank() throws Exception {
        JsonNode owner = register();
        long tenantId = owner.path("workspaces").path(0).path("id").asLong();
        long kbId = createKb(owner, tenantId);
        uploadAndWait(owner, tenantId, kbId);
        long applicationId = createApplication(owner, tenantId, kbId);

        MvcResult initial = mockMvc.perform(post("/api/v1/chat/stream")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer "
                                + owner.path("accessToken").asText())
                        .header(TENANT_HEADER, tenantId)
                        .accept(MediaType.TEXT_EVENT_STREAM)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "question", "What is the refund policy?",
                                "kbIds", java.util.List.of(kbId),
                                "applicationId", applicationId,
                                "rerankEnabled", true
                        ))))
                .andExpect(request().asyncStarted())
                .andReturn();

        MvcResult completed = mockMvc.perform(asyncDispatch(initial))
                .andExpect(status().isOk())
                .andReturn();
        String sse = completed.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(sse).contains("event: citations")
                .contains("\"rerankScore\":\"")
                .contains("event: done");

        Long conversationId = jdbcTemplate.queryForObject("""
                SELECT id FROM chat_conversation
                WHERE tenant_id = ? AND user_id = ?
                """, Long.class, tenantId, owner.path("userInfo").path("id").asLong());
        Long boundApplication = jdbcTemplate.queryForObject("""
                SELECT application_id FROM chat_conversation WHERE id = ?
                """, Long.class, conversationId);
        assertThat(boundApplication).isEqualTo(applicationId);

        Long rerankRecords = jdbcTemplate.queryForObject("""
                SELECT count(*) FROM ai_usage_record
                WHERE tenant_id = ? AND usage_type = 'RERANK'
                """, Long.class, tenantId);
        assertThat(rerankRecords).isPositive();
    }

    @Test
    void noKnowledgeBaseProducesAnswerWithoutCitations() throws Exception {
        JsonNode owner = register();
        long tenantId = owner.path("workspaces").path(0).path("id").asLong();

        MvcResult initial = mockMvc.perform(post("/api/v1/chat/stream")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer "
                                + owner.path("accessToken").asText())
                        .header(TENANT_HEADER, tenantId)
                        .accept(MediaType.TEXT_EVENT_STREAM)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "question", "没有资料时怎么办？",
                                "rerankEnabled", false
                        ))))
                .andExpect(request().asyncStarted())
                .andReturn();

        MvcResult completed = mockMvc.perform(asyncDispatch(initial))
                .andExpect(status().isOk())
                .andReturn();
        String sse = completed.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(sse).contains("event: citations")
                .contains("event: token")
                .contains("event: done");
    }

    @Test
    void conversationIsNotVisibleToAnotherUser() throws Exception {
        JsonNode owner = register();
        JsonNode other = register();
        long tenantId = owner.path("workspaces").path(0).path("id").asLong();
        addMember(tenantId, other.path("userInfo").path("id").asLong());

        MvcResult created = mockMvc.perform(post("/api/v1/chat/conversations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer "
                                + owner.path("accessToken").asText())
                        .header(TENANT_HEADER, tenantId))
                .andExpect(status().isOk())
                .andReturn();
        long conversationId = objectMapper.readTree(
                        created.getResponse().getContentAsString()
                ).path("data").path("id").asLong();

        mockMvc.perform(get("/api/v1/chat/conversations/" + conversationId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer "
                                + other.path("accessToken").asText())
                        .header(TENANT_HEADER, tenantId))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(404));

        mockMvc.perform(delete("/api/v1/chat/conversations/" + conversationId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer "
                                + owner.path("accessToken").asText())
                        .header(TENANT_HEADER, tenantId))
                .andExpect(status().isOk());
    }

    @Test
    void unreadableKnowledgeBaseIsRejectedBeforeStreaming() throws Exception {
        JsonNode owner = register();
        JsonNode other = register();
        long tenantId = owner.path("workspaces").path(0).path("id").asLong();
        long kbId = createKb(owner, tenantId);

        mockMvc.perform(post("/api/v1/chat/stream")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer "
                                + other.path("accessToken").asText())
                        .header(TENANT_HEADER, tenantId)
                        .accept(MediaType.TEXT_EVENT_STREAM)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "question", "越权问题",
                                "kbIds", java.util.List.of(kbId),
                                "rerankEnabled", false
                        ))))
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

    private long createKb(JsonNode owner, long tenantId) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/knowledge-bases")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer "
                                + owner.path("accessToken").asText())
                        .header(TENANT_HEADER, tenantId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Chat KB",
                                "visibility", "ALL",
                                "chunkSize", 128,
                                "chunkOverlap", 16
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString())
                .path("data").path("id").asLong();
    }

    private long createApplication(JsonNode owner, long tenantId, long kbId) throws Exception {
        MvcResult created = mockMvc.perform(post("/api/v1/applications")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer "
                                + owner.path("accessToken").asText())
                        .header(TENANT_HEADER, tenantId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Chat App",
                                "type", "CUSTOMER_SUPPORT",
                                "systemPrompt", "Use the provided policy documents.",
                                "llmModel", "local-extractive",
                                "rerankModel", "local-lexical",
                                "knowledgeBaseIds", java.util.List.of(kbId)
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        long appId = objectMapper.readTree(created.getResponse().getContentAsString())
                .path("data").path("id").asLong();
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .patch("/api/v1/applications/" + appId + "/publish")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer "
                                + owner.path("accessToken").asText())
                        .header(TENANT_HEADER, tenantId))
                .andExpect(status().isOk());
        return appId;
    }

    private long uploadAndWait(JsonNode owner, long tenantId, long kbId) throws Exception {
        String text = "退款政策：购买后 7 天内可申请无理由退款。".repeat(10);
        MvcResult upload = mockMvc.perform(multipart(
                                "/api/v1/knowledge-bases/" + kbId + "/documents"
                        )
                        .file(new MockMultipartFile(
                                "file", "policy.txt", "text/plain",
                                text.getBytes(StandardCharsets.UTF_8)
                        ))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer "
                                + owner.path("accessToken").asText())
                        .header(TENANT_HEADER, tenantId))
                .andExpect(status().isOk())
                .andReturn();
        long documentId = objectMapper.readTree(upload.getResponse().getContentAsString())
                .path("data").path("id").asLong();

        long deadline = System.currentTimeMillis() + 15_000;
        while (System.currentTimeMillis() < deadline) {
            MvcResult status = mockMvc.perform(get(
                                    "/api/v1/documents/" + documentId + "/status"
                            )
                            .header(HttpHeaders.AUTHORIZATION, "Bearer "
                                    + owner.path("accessToken").asText())
                            .header(TENANT_HEADER, tenantId))
                    .andExpect(status().isOk())
                    .andReturn();
            String value = objectMapper.readTree(status.getResponse().getContentAsString())
                    .path("data").path("status").asText();
            if ("COMPLETED".equals(value)) {
                return documentId;
            }
            if ("FAILED".equals(value)) {
                throw new AssertionError("document pipeline failed");
            }
            Thread.sleep(150);
        }
        throw new AssertionError("document did not complete");
    }

    private JsonNode register() throws Exception {
        String username = "p4_" + UUID.randomUUID().toString().substring(0, 8);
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
