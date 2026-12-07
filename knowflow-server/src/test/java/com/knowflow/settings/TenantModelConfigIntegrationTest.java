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
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.util.FileSystemUtils;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class TenantModelConfigIntegrationTest {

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
                WHERE user_id IN (SELECT id FROM sys_user WHERE username LIKE 'p7cfg_%')
                """);
        jdbcTemplate.update("""
                DELETE FROM sys_tenant
                WHERE owner_user_id IN (SELECT id FROM sys_user WHERE username LIKE 'p7cfg_%')
                """);
        jdbcTemplate.update("DELETE FROM sys_user WHERE username LIKE 'p7cfg_%'");
        FileSystemUtils.deleteRecursively(Path.of("target/test-uploads").toFile());
    }

    @Test
    void tenantTopKChunkSizeAndOverlapAreApplied() throws Exception {
        JsonNode tenantA = register();
        JsonNode tenantB = register();
        long a = tenantA.path("workspaces").path(0).path("id").asLong();
        long b = tenantB.path("workspaces").path(0).path("id").asLong();

        configure(tenantA, a, 1, 128, 16, false, 0.0);
        configure(tenantB, b, 5, 512, 64, false, 0.0);

        long kba = createKb(tenantA, a);
        long kbb = createKb(tenantB, b);
        String text = "退款政策与售后处理规范。".repeat(80);
        long docA = uploadAndWait(tenantA, a, kba, text);
        long docB = uploadAndWait(tenantB, b, kbb, text);

        int chunksA = documentStatus(tenantA, a, docA).path("chunkCount").asInt();
        int chunksB = documentStatus(tenantB, b, docB).path("chunkCount").asInt();
        assertThat(chunksA).isGreaterThan(chunksB);

        MvcResult async = mockMvc.perform(post("/api/v1/chat/stream")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer "
                                + tenantA.path("accessToken").asText())
                        .header(TENANT_HEADER, a)
                        .accept(MediaType.TEXT_EVENT_STREAM)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "question", "退款政策",
                                "kbIds", java.util.List.of(kba),
                                "rerankEnabled", false
                        ))))
                .andExpect(request().asyncStarted())
                .andReturn();
        String sseA = mockMvc.perform(asyncDispatch(async))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(sseA).contains("topK=1");

        MvcResult asyncB = mockMvc.perform(post("/api/v1/chat/stream")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer "
                                + tenantB.path("accessToken").asText())
                        .header(TENANT_HEADER, b)
                        .accept(MediaType.TEXT_EVENT_STREAM)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "question", "退款政策",
                                "kbIds", java.util.List.of(kbb),
                                "rerankEnabled", false
                        ))))
                .andExpect(request().asyncStarted())
                .andReturn();
        String sseB = mockMvc.perform(asyncDispatch(asyncB))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(sseB).contains("topK=5");
    }

    @Test
    void tenantRerankThresholdIsApplied() throws Exception {
        JsonNode tenantA = register();
        JsonNode tenantB = register();
        long a = tenantA.path("workspaces").path(0).path("id").asLong();
        long b = tenantB.path("workspaces").path(0).path("id").asLong();
        configure(tenantA, a, 5, 512, 64, true, 0.0);
        configure(tenantB, b, 5, 512, 64, true, 0.9);

        long kba = createKb(tenantA, a);
        long kbb = createKb(tenantB, b);
        String text = "refund policy within 7 days. ".repeat(30);
        uploadAndWait(tenantA, a, kba, text);
        uploadAndWait(tenantB, b, kbb, text);
        String question = "refund policy holiday";

        String sseA = chat(tenantA, a, kba, question);
        String sseB = chat(tenantB, b, kbb, question);
        assertThat(citations(sseA)).contains("docId");
        assertThat(citations(sseB)).doesNotContain("docId");
    }

    private String chat(JsonNode owner, long tenantId, long kbId, String question)
            throws Exception {
        MvcResult async = mockMvc.perform(post("/api/v1/chat/stream")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer "
                                + owner.path("accessToken").asText())
                        .header(TENANT_HEADER, tenantId)
                        .accept(MediaType.TEXT_EVENT_STREAM)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "question", question,
                                "kbIds", java.util.List.of(kbId),
                                "rerankEnabled", true
                        ))))
                .andExpect(request().asyncStarted())
                .andReturn();
        return mockMvc.perform(asyncDispatch(async))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private String citations(String sse) {
        String marker = "event: citations";
        int event = sse.indexOf(marker);
        if (event < 0) {
            return "";
        }
        int data = sse.indexOf("data:", event);
        int end = sse.indexOf("\n\n", data);
        return end < 0 ? sse.substring(data) : sse.substring(data, end);
    }

    private void configure(
            JsonNode owner,
            long tenantId,
            int topK,
            int chunkSize,
            int overlap,
            boolean rerankEnabled,
            double rerankThreshold
    ) throws Exception {
        mockMvc.perform(put("/api/v1/settings/models")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer "
                                + owner.path("accessToken").asText())
                        .header(TENANT_HEADER, tenantId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "llmModel", "local-extractive",
                                "llmEndpoint", "",
                                "llmTemperature", 0.2,
                                "llmMaxTokens", 1024,
                                "rerankEnabled", rerankEnabled,
                                "rerankModel", "local-lexical",
                                "rerankScoreThreshold", rerankThreshold,
                                "topK", topK,
                                "chunkSize", chunkSize,
                                "chunkOverlap", overlap
                        ))))
                .andExpect(status().isOk());
    }

    private long createKb(JsonNode owner, long tenantId) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/knowledge-bases")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer "
                                + owner.path("accessToken").asText())
                        .header(TENANT_HEADER, tenantId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Config KB " + tenantId,
                                "visibility", "ALL"
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString())
                .path("data").path("id").asLong();
    }

    private long uploadAndWait(JsonNode owner, long tenantId, long kbId, String text)
            throws Exception {
        MvcResult upload = mockMvc.perform(multipart(
                                "/api/v1/knowledge-bases/" + kbId + "/documents"
                        )
                        .file(new MockMultipartFile(
                                "file", "config.txt", "text/plain",
                                text.getBytes(StandardCharsets.UTF_8)
                        ))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer "
                                + owner.path("accessToken").asText())
                        .header(TENANT_HEADER, tenantId))
                .andExpect(status().isOk())
                .andReturn();
        long id = objectMapper.readTree(upload.getResponse().getContentAsString())
                .path("data").path("id").asLong();
        long deadline = System.currentTimeMillis() + 15_000;
        while (System.currentTimeMillis() < deadline) {
            JsonNode status = documentStatus(owner, tenantId, id);
            if ("COMPLETED".equals(status.path("status").asText())) {
                return id;
            }
            Thread.sleep(150);
        }
        throw new AssertionError("document did not complete");
    }

    private JsonNode documentStatus(JsonNode owner, long tenantId, long documentId) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/v1/documents/" + documentId + "/status")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer "
                                + owner.path("accessToken").asText())
                        .header(TENANT_HEADER, tenantId))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).path("data");
    }

    private JsonNode register() throws Exception {
        String username = "p7cfg_" + UUID.randomUUID().toString().substring(0, 8);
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
