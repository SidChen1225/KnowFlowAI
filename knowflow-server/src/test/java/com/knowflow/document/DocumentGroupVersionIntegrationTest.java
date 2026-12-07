package com.knowflow.document;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.knowflow.chat.rag.RagRetriever;
import com.knowflow.chat.rag.RetrievalResult;
import com.knowflow.knowledge.service.KnowledgeAccessService;
import com.knowflow.tenant.enums.TenantRole;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.FileSystemUtils;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class DocumentGroupVersionIntegrationTest {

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
    private PlatformTransactionManager transactionManager;

    @AfterEach
    void cleanup() {
        jdbcTemplate.update("""
                DELETE FROM sys_refresh_token
                WHERE user_id IN (SELECT id FROM sys_user WHERE username LIKE 'v7_%')
                """);
        jdbcTemplate.update("""
                DELETE FROM sys_tenant
                WHERE owner_user_id IN (SELECT id FROM sys_user WHERE username LIKE 'v7_%')
                """);
        jdbcTemplate.update("DELETE FROM sys_user WHERE username LIKE 'v7_%'");
        FileSystemUtils.deleteRecursively(Path.of("target/test-uploads").toFile());
    }

    @Test
    void versionHistoryIsTenantScopedAndCurrentVersionIsMarked() throws Exception {
        Account owner = register();
        long kbId = createKb(owner, "Version API KB");
        Uploaded uploaded = uploadAndWait(owner, kbId, "version-api", 40);

        mockMvc.perform(get("/api/v1/documents/" + uploaded.documentId() + "/versions")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + owner.accessToken())
                        .header(TENANT_HEADER, owner.tenantId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].versionNumber").value(1))
                .andExpect(jsonPath("$.data[0].lifecycleStatus").value("PUBLISHED"))
                .andExpect(jsonPath("$.data[0].currentPublished").value(true));

        Account other = register();
        mockMvc.perform(get("/api/v1/documents/" + uploaded.documentId() + "/versions")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + other.accessToken())
                        .header(TENANT_HEADER, other.tenantId()))
                .andExpect(status().isNotFound());
    }

    @Test
    void draftExpiredAndSoftDeletedVersionsAreNotRetrieved() throws Exception {
        Account owner = register();
        long kbId = createKb(owner, "RAG Lifecycle KB");
        Uploaded uploaded = uploadAndWait(owner, kbId, "lifecycle-marker", 50);

        KnowledgeAccessService.Actor actor = new KnowledgeAccessService.Actor(
                owner.userId(), TenantRole.OWNER, null
        );
        assertThat(ragRetriever.retrieve(
                owner.tenantId(), actor, List.of(kbId), "lifecycle-marker", 10
        ).chunks()).isNotEmpty();

        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        tx.executeWithoutResult(status -> {
            jdbcTemplate.update("""
                    UPDATE document SET lifecycle_status = 'DRAFT'
                    WHERE id = ? AND tenant_id = ?
                    """, uploaded.documentId(), owner.tenantId());
            jdbcTemplate.update("""
                    UPDATE document_group SET current_published_version_id = NULL
                    WHERE id = ? AND tenant_id = ?
                    """, uploaded.groupId(), owner.tenantId());
        });
        assertThat(ragRetriever.retrieve(
                owner.tenantId(), actor, List.of(kbId), "lifecycle-marker", 10
        ).chunks()).isEmpty();

        tx.executeWithoutResult(status -> {
            jdbcTemplate.update("""
                    UPDATE document SET lifecycle_status = 'PUBLISHED',
                        expires_at = now() - interval '1 day'
                    WHERE id = ? AND tenant_id = ?
                    """, uploaded.documentId(), owner.tenantId());
            jdbcTemplate.update("""
                    UPDATE document_group SET current_published_version_id = ?
                    WHERE id = ? AND tenant_id = ?
                    """, uploaded.documentId(), uploaded.groupId(), owner.tenantId());
        });
        assertThat(ragRetriever.retrieve(
                owner.tenantId(), actor, List.of(kbId), "lifecycle-marker", 10
        ).chunks()).isEmpty();

        tx.executeWithoutResult(status -> jdbcTemplate.update("""
                UPDATE document SET expires_at = NULL
                WHERE id = ? AND tenant_id = ?
                """, uploaded.documentId(), owner.tenantId()));

        long chunksBefore = jdbcTemplate.queryForObject("""
                SELECT count(*) FROM document_chunk
                WHERE document_id = ? AND tenant_id = ?
                """, Long.class, uploaded.documentId(), owner.tenantId());
        mockMvc.perform(delete("/api/v1/documents/" + uploaded.documentId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + owner.accessToken())
                        .header(TENANT_HEADER, owner.tenantId()))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/documents/" + uploaded.documentId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + owner.accessToken())
                        .header(TENANT_HEADER, owner.tenantId()))
                .andExpect(status().isNotFound());
        assertThat(jdbcTemplate.queryForObject("""
                SELECT count(*) FROM document_chunk
                WHERE document_id = ? AND tenant_id = ?
                """, Long.class, uploaded.documentId(), owner.tenantId()))
                .isEqualTo(chunksBefore);
        assertThat(ragRetriever.retrieve(
                owner.tenantId(), actor, List.of(kbId), "lifecycle-marker", 10
        ).chunks()).isEmpty();
    }

    @Test
    void databaseRejectsCrossTenantPointerAndDuplicatePublishedVersion() throws Exception {
        Account owner = register();
        Account other = register();
        long kbA = createKb(owner, "Pointer A");
        long kbB = createKb(other, "Pointer B");
        Uploaded docA = uploadAndWait(owner, kbA, "pointer-a", 20);
        Uploaded docB = uploadAndWait(other, kbB, "pointer-b", 20);

        assertThatThrownBy(() -> jdbcTemplate.update("""
                UPDATE document_group SET current_published_version_id = ?
                WHERE id = ? AND tenant_id = ?
                """, docB.documentId(), docA.groupId(), owner.tenantId()))
                .isInstanceOf(DataIntegrityViolationException.class);

        assertThatThrownBy(() -> jdbcTemplate.update("""
                INSERT INTO document (
                    tenant_id, knowledge_base_id, document_group_id,
                    version_number, file_name, file_ext, mime_type, file_size,
                    storage_key, status, current_stage, page_count, chunk_count,
                    created_by, lifecycle_status
                ) VALUES (?, ?, ?, 2, 'duplicate.txt', 'txt', 'text/plain', 1,
                          ?, 'COMPLETED', 'DONE', 1, 0, ?, 'PUBLISHED')
                """, owner.tenantId(), kbA, docA.groupId(),
                "dup-" + UUID.randomUUID(), owner.userId()))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void oldReindexIsBlockedWhenPublishedVersionsExist() throws Exception {
        Account owner = register();
        long kbId = createKb(owner, "Reindex Guard KB");
        uploadAndWait(owner, kbId, "reindex-guard", 20);

        mockMvc.perform(post("/api/v1/knowledge-bases/" + kbId + "/reindex")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + owner.accessToken())
                        .header(TENANT_HEADER, owner.tenantId()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(409));
    }

    private Account register() throws Exception {
        String username = "v7_" + UUID.randomUUID().toString().substring(0, 8);
        MvcResult result = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "username", username,
                                "email", username + "@example.com",
                                "password", "Test123456"
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode data = objectMapper.readTree(result.getResponse().getContentAsString())
                .path("data");
        return new Account(
                data.path("accessToken").asText(),
                data.path("userInfo").path("id").asLong(),
                data.path("workspaces").path(0).path("id").asLong()
        );
    }

    private long createKb(Account owner, String name) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/knowledge-bases")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + owner.accessToken())
                        .header(TENANT_HEADER, owner.tenantId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", name + " " + UUID.randomUUID().toString().substring(0, 6),
                                "visibility", "ALL",
                                "chunkSize", 256,
                                "chunkOverlap", 32
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString())
                .path("data").path("id").asLong();
    }

    private Uploaded uploadAndWait(
            Account owner,
            long kbId,
            String marker,
            int repeats
    ) throws Exception {
        String text = (marker + " document lifecycle marker. ").repeat(repeats);
        MvcResult uploaded = mockMvc.perform(multipart(
                                "/api/v1/knowledge-bases/" + kbId + "/documents")
                        .file(new MockMultipartFile(
                                "file", "v7.txt", "text/plain",
                                text.getBytes(StandardCharsets.UTF_8)
                        ))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + owner.accessToken())
                        .header(TENANT_HEADER, owner.tenantId()))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode data = objectMapper.readTree(uploaded.getResponse().getContentAsString())
                .path("data");
        long documentId = data.path("id").asLong();
        long groupId = data.path("documentGroupId").asLong();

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
                return new Uploaded(documentId, groupId);
            }
            if ("FAILED".equals(value)) {
                throw new AssertionError("Document pipeline failed");
            }
            Thread.sleep(200);
        }
        throw new AssertionError("Document pipeline timeout");
    }

    private record Account(String accessToken, long userId, long tenantId) {
    }

    private record Uploaded(long documentId, long groupId) {
    }
}
