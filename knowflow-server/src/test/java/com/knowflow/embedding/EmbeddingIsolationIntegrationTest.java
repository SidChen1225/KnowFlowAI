package com.knowflow.embedding;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.knowflow.chat.rag.RagChunk;
import com.knowflow.chat.rag.RagRetriever;
import com.knowflow.chat.rag.RetrievalResult;
import com.knowflow.common.exception.BusinessException;
import com.knowflow.embedding.migration.EmbeddingReindexWorker;
import com.knowflow.knowledge.service.KnowledgeAccessService;
import com.knowflow.tenant.enums.TenantRole;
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
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.util.FileSystemUtils;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = "knowflow.embedding.reindex-interval-ms=3600000")
class EmbeddingIsolationIntegrationTest {

    private static final String TENANT_HEADER = "X-Tenant-Id";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private RagRetriever ragRetriever;
    @Autowired
    private EmbeddingReindexWorker reindexWorker;

    @AfterEach
    void cleanup() {
        jdbcTemplate.update("""
                DELETE FROM embedding_reindex_job
                WHERE tenant_id IN (
                    SELECT id FROM sys_tenant
                    WHERE owner_user_id IN (
                        SELECT id FROM sys_user WHERE username LIKE 'v6_%'
                    )
                )
                """);
        jdbcTemplate.update("""
                DELETE FROM sys_refresh_token
                WHERE user_id IN (SELECT id FROM sys_user WHERE username LIKE 'v6_%')
                """);
        jdbcTemplate.update("""
                DELETE FROM sys_tenant
                WHERE owner_user_id IN (SELECT id FROM sys_user WHERE username LIKE 'v6_%')
                """);
        jdbcTemplate.update("DELETE FROM sys_user WHERE username LIKE 'v6_%'");
        FileSystemUtils.deleteRecursively(Path.of("target/test-uploads").toFile());
    }

    @Test
    void onlyMatchingModelDimensionAndReadyVectorsAreRetrieved() throws Exception {
        registration owner = register();
        long kbId = createKb(owner, "V6 isolation KB");
        uploadAndWait(owner, kbId, "refund", 100);

        long total = jdbcTemplate.queryForObject("""
                SELECT count(*) FROM document_chunk
                WHERE tenant_id = ? AND knowledge_base_id = ?
                """, Long.class, owner.tenantId(), kbId);
        assertThat(total).isGreaterThan(3);

        Long fakeModelId = jdbcTemplate.queryForObject("""
                SELECT id FROM document_chunk
                WHERE tenant_id = ? AND knowledge_base_id = ?
                ORDER BY id DESC LIMIT 1
                """, Long.class, owner.tenantId(), kbId);
        Long pendingId = jdbcTemplate.queryForObject("""
                SELECT id FROM document_chunk
                WHERE tenant_id = ? AND knowledge_base_id = ?
                ORDER BY id DESC OFFSET 1 LIMIT 1
                """, Long.class, owner.tenantId(), kbId);
        Long wrongDimensionId = jdbcTemplate.queryForObject("""
                SELECT id FROM document_chunk
                WHERE tenant_id = ? AND knowledge_base_id = ?
                ORDER BY id DESC OFFSET 2 LIMIT 1
                """, Long.class, owner.tenantId(), kbId);

        jdbcTemplate.update("""
                UPDATE document_chunk SET embedding_model = 'gemini-embedding-001'
                WHERE id = ? AND tenant_id = ?
                """, fakeModelId, owner.tenantId());
        jdbcTemplate.update("""
                UPDATE document_chunk SET embedding_status = 'PENDING'
                WHERE id = ? AND tenant_id = ?
                """, pendingId, owner.tenantId());
        jdbcTemplate.update("""
                UPDATE document_chunk SET embedding_dimension = 512
                WHERE id = ? AND tenant_id = ?
                """, wrongDimensionId, owner.tenantId());

        List<Long> excluded = List.of(fakeModelId, pendingId, wrongDimensionId);
        RetrievalResult result = ragRetriever.retrieve(
                owner.tenantId(),
                new KnowledgeAccessService.Actor(owner.userId(), TenantRole.OWNER, null),
                List.of(kbId),
                "refund",
                20
        );
        assertThat(result.chunks()).isNotEmpty();
        assertThat(result.chunks())
                .extracting(RagChunk::chunkId)
                .noneMatch(excluded::contains);
        assertThat(result.sqlFilter()).contains("embeddingModel=local-hash-768");
        assertThat(result.sqlFilter()).contains("embeddingDimension=768");

        jdbcTemplate.update("""
                UPDATE knowledge_base SET embedding_model = 'gemini-embedding-001'
                WHERE id = ? AND tenant_id = ?
                """, kbId, owner.tenantId());
        assertThatThrownBy(() -> ragRetriever.retrieve(
                owner.tenantId(),
                new KnowledgeAccessService.Actor(owner.userId(), TenantRole.OWNER, null),
                List.of(kbId),
                "refund",
                5
        )).isInstanceOf(BusinessException.class)
                .hasMessageContaining("向量模型与当前 Provider 不一致");
    }

    @Test
    void migrationUpdatesMetadataWithoutDeletingChunksAndIsBlockedWhileActive() throws Exception {
        registration owner = register();
        long kbId = createKb(owner, "V6 migration KB");
        uploadAndWait(owner, kbId, "migration", 80);

        Long chunks = jdbcTemplate.queryForObject("""
                SELECT count(*) FROM document_chunk
                WHERE tenant_id = ? AND knowledge_base_id = ?
                """, Long.class, owner.tenantId(), kbId);

        jdbcTemplate.update("""
                UPDATE knowledge_base SET embedding_model = 'legacy-test-768'
                WHERE id = ? AND tenant_id = ?
                """, kbId, owner.tenantId());
        jdbcTemplate.update("""
                UPDATE document_chunk
                SET embedding_model = 'legacy-test-768',
                    embedding_dimension = 768,
                    embedding_status = 'READY'
                WHERE knowledge_base_id = ? AND tenant_id = ?
                """, kbId, owner.tenantId());

        MvcResult started = mockMvc.perform(
                        post("/api/v1/knowledge-bases/" + kbId + "/embedding-reindex")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + owner.accessToken())
                                .header(TENANT_HEADER, owner.tenantId()))
                .andExpect(status().isOk())
                .andReturn();
        long jobId = objectMapper.readTree(started.getResponse().getContentAsString())
                .path("data").path("id").asLong();

        mockMvc.perform(post("/api/v1/knowledge-bases/" + kbId + "/embedding-reindex")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + owner.accessToken())
                        .header(TENANT_HEADER, owner.tenantId()))
                .andExpect(status().isConflict());

        reindexWorker.tick();

        String status;
        long deadline = System.currentTimeMillis() + 20_000;
        do {
            status = jdbcTemplate.queryForObject("""
                    SELECT status FROM embedding_reindex_job
                    WHERE id = ? AND tenant_id = ?
                    """, String.class, jobId, owner.tenantId());
            if ("COMPLETED".equals(status) || "FAILED".equals(status)) {
                break;
            }
            Thread.sleep(200);
        } while (System.currentTimeMillis() < deadline);

        assertThat(status).isEqualTo("COMPLETED");
        assertThat(jdbcTemplate.queryForObject("""
                SELECT count(*) FROM embedding_reindex_job
                WHERE id = ? AND tenant_id = ? AND failed_chunks = 0
                """, Long.class, jobId, owner.tenantId())).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject("""
                SELECT count(*) FROM document_chunk
                WHERE tenant_id = ? AND knowledge_base_id = ?
                """, Long.class, owner.tenantId(), kbId)).isEqualTo(chunks);
        assertThat(jdbcTemplate.queryForObject("""
                SELECT count(*) FROM document_chunk
                WHERE tenant_id = ? AND knowledge_base_id = ?
                  AND embedding_model = 'local-hash-768'
                  AND embedding_dimension = 768
                  AND embedding_status = 'READY'
                """, Long.class, owner.tenantId(), kbId)).isEqualTo(chunks);
        assertThat(jdbcTemplate.queryForObject("""
                SELECT embedding_model FROM knowledge_base
                WHERE id = ? AND tenant_id = ?
                """, String.class, kbId, owner.tenantId())).isEqualTo("local-hash-768");

        mockMvc.perform(post("/api/v1/knowledge-bases/" + kbId + "/embedding-reindex")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + owner.accessToken())
                        .header(TENANT_HEADER, owner.tenantId()))
                .andExpect(status().isConflict());
    }

    @Test
    void failedMigrationKeepsOldVectorsAndCanBeRetried() throws Exception {
        registration owner = register();
        long kbId = createKb(owner, "V6 failure KB");
        uploadAndWait(owner, kbId, "failure", 60);

        jdbcTemplate.update("""
                UPDATE knowledge_base SET embedding_model = 'legacy-failure-768'
                WHERE id = ? AND tenant_id = ?
                """, kbId, owner.tenantId());
        jdbcTemplate.update("""
                UPDATE document_chunk
                SET embedding_model = 'legacy-failure-768',
                    embedding_dimension = 768,
                    embedding_status = 'READY'
                WHERE knowledge_base_id = ? AND tenant_id = ?
                """, kbId, owner.tenantId());

        long failedJobId = startJob(owner, kbId);
        jdbcTemplate.update("""
                UPDATE embedding_reindex_job
                SET target_embedding_dimension = 512
                WHERE id = ? AND tenant_id = ?
                """, failedJobId, owner.tenantId());
        reindexWorker.tick();

        assertThat(jobStatus(owner, failedJobId)).isEqualTo("FAILED");
        assertThat(jdbcTemplate.queryForObject("""
                SELECT count(*) FROM document_chunk
                WHERE tenant_id = ? AND knowledge_base_id = ?
                  AND embedding_model = 'legacy-failure-768'
                  AND embedding IS NOT NULL
                """, Long.class, owner.tenantId(), kbId)).isPositive();
        assertThat(jdbcTemplate.queryForObject("""
                SELECT embedding_model FROM knowledge_base
                WHERE id = ? AND tenant_id = ?
                """, String.class, kbId, owner.tenantId())).isEqualTo("legacy-failure-768");

        long retryJobId = startJob(owner, kbId);
        reindexWorker.tick();
        assertThat(jobStatus(owner, retryJobId)).isEqualTo("COMPLETED");
        assertThat(jdbcTemplate.queryForObject("""
                SELECT count(*) FROM document_chunk
                WHERE tenant_id = ? AND knowledge_base_id = ?
                  AND embedding_model = 'local-hash-768'
                  AND embedding_status = 'READY'
                """, Long.class, owner.tenantId(), kbId)).isPositive();
    }

    private long startJob(registration owner, long kbId) throws Exception {
        MvcResult result = mockMvc.perform(
                        post("/api/v1/knowledge-bases/" + kbId + "/embedding-reindex")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + owner.accessToken())
                                .header(TENANT_HEADER, owner.tenantId()))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString())
                .path("data").path("id").asLong();
    }

    private String jobStatus(registration owner, long jobId) {
        return jdbcTemplate.queryForObject("""
                SELECT status FROM embedding_reindex_job
                WHERE id = ? AND tenant_id = ?
                """, String.class, jobId, owner.tenantId());
    }

    private registration register() throws Exception {
        String username = "v6_" + UUID.randomUUID().toString().substring(0, 8);
        MvcResult result = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "username", username,
                                "email", username + "@example.com",
                                "password", "Test123456"
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode data = objectMapper.readTree(result.getResponse().getContentAsString()).path("data");
        return new registration(
                data.path("accessToken").asText(),
                data.path("userInfo").path("id").asLong(),
                data.path("workspaces").path(0).path("id").asLong()
        );
    }

    private long createKb(registration owner, String name) throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("name", name + " " + UUID.randomUUID().toString().substring(0, 6));
        body.put("visibility", "ALL");
        body.put("chunkSize", 256);
        body.put("chunkOverlap", 32);
        MvcResult result = mockMvc.perform(post("/api/v1/knowledge-bases")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + owner.accessToken())
                        .header(TENANT_HEADER, owner.tenantId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString())
                .path("data").path("id").asLong();
    }

    private void uploadAndWait(
            registration owner,
            long kbId,
            String marker,
            int repeats
    ) throws Exception {
        String text = (marker + " policy and refund support details. ").repeat(repeats);
        MvcResult uploaded = mockMvc.perform(multipart(
                                "/api/v1/knowledge-bases/" + kbId + "/documents")
                        .file(new MockMultipartFile(
                                "file", "v6.txt", "text/plain",
                                text.getBytes(StandardCharsets.UTF_8)
                        ))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + owner.accessToken())
                        .header(TENANT_HEADER, owner.tenantId()))
                .andExpect(status().isOk())
                .andReturn();
        long documentId = objectMapper.readTree(uploaded.getResponse().getContentAsString())
                .path("data").path("id").asLong();

        long deadline = System.currentTimeMillis() + 15_000;
        while (System.currentTimeMillis() < deadline) {
            MvcResult status = mockMvc.perform(get("/api/v1/documents/" + documentId + "/status")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + owner.accessToken())
                            .header(TENANT_HEADER, owner.tenantId()))
                    .andExpect(status().isOk())
                    .andReturn();
            String value = objectMapper.readTree(status.getResponse().getContentAsString())
                    .path("data").path("status").asText();
            if ("COMPLETED".equals(value)) {
                return;
            }
            if ("FAILED".equals(value)) {
                throw new AssertionError("Document pipeline failed");
            }
            Thread.sleep(200);
        }
        throw new AssertionError("Document pipeline timeout");
    }

    private record registration(String accessToken, long userId, long tenantId) {
    }
}
