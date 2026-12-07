package com.knowflow.document;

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
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class DocumentPipelineIntegrationTest {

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
                WHERE user_id IN (SELECT id FROM sys_user WHERE username LIKE 'p3_%')
                """);
        jdbcTemplate.update("""
                DELETE FROM sys_tenant
                WHERE owner_user_id IN (SELECT id FROM sys_user WHERE username LIKE 'p3_%')
                """);
        jdbcTemplate.update("DELETE FROM sys_user WHERE username LIKE 'p3_%'");
        FileSystemUtils.deleteRecursively(Path.of("target/test-uploads").toFile());
    }

    @Test
    void textUploadCompletesSevenStagePipelineAndStoresEmbeddings() throws Exception {
        JsonNode owner = register();
        long tenantId = owner.path("workspaces").path(0).path("id").asLong();
        long kbId = createKb(owner, tenantId);

        String text = "KnowFlow AI 文档处理测试。".repeat(80);
        JsonNode uploaded = upload(
                owner, tenantId, kbId,
                new MockMultipartFile(
                        "file", "sample.txt", "text/plain",
                        text.getBytes(StandardCharsets.UTF_8)
                )
        );
        long documentId = uploaded.path("id").asLong();
        assertThat(uploaded.path("status").asText()).isEqualTo("PENDING");

        JsonNode completed = waitForStatus(
                owner, tenantId, documentId, "COMPLETED", 15_000
        );
        assertThat(completed.path("currentStage").asText()).isEqualTo("DONE");
        assertThat(completed.path("chunkCount").asInt()).isPositive();
        assertThat(completed.path("pageCount").asInt()).isEqualTo(1);

        Long embedded = jdbcTemplate.queryForObject("""
                SELECT count(*)
                FROM document_chunk
                WHERE document_id = ?
                  AND tenant_id = ?
                  AND embedding IS NOT NULL
                """, Long.class, documentId, tenantId);
        Long total = jdbcTemplate.queryForObject("""
                SELECT count(*)
                FROM document_chunk
                WHERE document_id = ?
                  AND tenant_id = ?
                """, Long.class, documentId, tenantId);
        assertThat(embedded).isEqualTo(total).isPositive();

        mockMvc.perform(get("/api/v1/documents/" + documentId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer "
                                + owner.path("accessToken").asText())
                        .header(TENANT_HEADER, tenantId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.knowledgeBaseId").value(kbId))
                .andExpect(jsonPath("$.data.status").value("COMPLETED"));

        mockMvc.perform(get("/api/v1/knowledge-bases/" + kbId + "/documents")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer "
                                + owner.path("accessToken").asText())
                        .header(TENANT_HEADER, tenantId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1));
    }

    @Test
    void unsupportedFileIsRejectedBeforeCreatingDocument() throws Exception {
        JsonNode owner = register();
        long tenantId = owner.path("workspaces").path(0).path("id").asLong();
        long kbId = createKb(owner, tenantId);

        mockMvc.perform(multipart("/api/v1/knowledge-bases/" + kbId + "/documents")
                        .file(new MockMultipartFile(
                                "file", "malware.exe", "application/octet-stream",
                                new byte[]{1, 2, 3}
                        ))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer "
                                + owner.path("accessToken").asText())
                        .header(TENANT_HEADER, tenantId))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value(422));

        Integer count = jdbcTemplate.queryForObject("""
                SELECT count(*) FROM document
                WHERE tenant_id = ? AND knowledge_base_id = ?
                """, Integer.class, tenantId, kbId);
        assertThat(count).isZero();
    }

    @Test
    void invalidPdfFailsAndCanBeRetried() throws Exception {
        JsonNode owner = register();
        long tenantId = owner.path("workspaces").path(0).path("id").asLong();
        long kbId = createKb(owner, tenantId);

        JsonNode uploaded = upload(
                owner, tenantId, kbId,
                new MockMultipartFile(
                        "file", "broken.pdf", "application/pdf",
                        "this is not a real pdf".getBytes(StandardCharsets.UTF_8)
                )
        );
        long documentId = uploaded.path("id").asLong();

        JsonNode failed = waitForStatus(owner, tenantId, documentId, "FAILED", 15_000);
        assertThat(failed.path("errorCode").asText()).isNotBlank();

        mockMvc.perform(post("/api/v1/documents/" + documentId + "/retry")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer "
                                + owner.path("accessToken").asText())
                        .header(TENANT_HEADER, tenantId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PENDING"));

        waitForStatus(owner, tenantId, documentId, "FAILED", 15_000);
    }

    @Test
    void completedDocumentCanBeDeleted() throws Exception {
        JsonNode owner = register();
        long tenantId = owner.path("workspaces").path(0).path("id").asLong();
        long kbId = createKb(owner, tenantId);

        JsonNode uploaded = upload(
                owner, tenantId, kbId,
                new MockMultipartFile(
                        "file", "delete-me.txt", "text/plain",
                        "delete me after processing".getBytes(StandardCharsets.UTF_8)
                )
        );
        long documentId = uploaded.path("id").asLong();
        waitForStatus(owner, tenantId, documentId, "COMPLETED", 15_000);

        mockMvc.perform(delete("/api/v1/documents/" + documentId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer "
                                + owner.path("accessToken").asText())
                        .header(TENANT_HEADER, tenantId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        mockMvc.perform(get("/api/v1/documents/" + documentId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer "
                                + owner.path("accessToken").asText())
                        .header(TENANT_HEADER, tenantId))
                .andExpect(status().isNotFound());
    }

    private JsonNode upload(
            JsonNode owner,
            long tenantId,
            long kbId,
            MultipartFile file
    ) throws Exception {
        MvcResult result = mockMvc.perform(multipart(
                                "/api/v1/knowledge-bases/" + kbId + "/documents"
                        )
                        .file((MockMultipartFile) file)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer "
                                + owner.path("accessToken").asText())
                        .header(TENANT_HEADER, tenantId))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString())
                .path("data");
    }

    private JsonNode waitForStatus(
            JsonNode owner,
            long tenantId,
            long documentId,
            String expected,
            long timeoutMs
    ) throws Exception {
        long deadline = System.currentTimeMillis() + timeoutMs;
        JsonNode last = null;
        while (System.currentTimeMillis() < deadline) {
            MvcResult result = mockMvc.perform(get(
                                    "/api/v1/documents/" + documentId + "/status"
                            )
                            .header(HttpHeaders.AUTHORIZATION, "Bearer "
                                    + owner.path("accessToken").asText())
                            .header(TENANT_HEADER, tenantId))
                    .andExpect(status().isOk())
                    .andReturn();
            last = objectMapper.readTree(result.getResponse().getContentAsString())
                    .path("data");
            if (expected.equals(last.path("status").asText())) {
                return last;
            }
            Thread.sleep(150);
        }
        throw new AssertionError("document did not reach " + expected + ": " + last);
    }

    private long createKb(JsonNode owner, long tenantId) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/knowledge-bases")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer "
                                + owner.path("accessToken").asText())
                        .header(TENANT_HEADER, tenantId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Pipeline KB",
                                "visibility", "ALL",
                                "chunkSize", 128,
                                "chunkOverlap", 16
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString())
                .path("data").path("id").asLong();
    }

    private JsonNode register() throws Exception {
        String username = "p3_" + UUID.randomUUID().toString().substring(0, 8);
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
