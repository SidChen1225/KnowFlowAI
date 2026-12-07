package com.knowflow.document;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.knowflow.document.entity.DocumentTask;
import com.knowflow.document.enums.DocumentTaskType;
import com.knowflow.document.mapper.DocumentTaskMapper;
import com.knowflow.document.messaging.DocumentTaskExchange;
import com.knowflow.document.messaging.DocumentTaskMessage;
import com.knowflow.document.messaging.DocumentTaskQueue;
import com.knowflow.document.messaging.DocumentTaskRoutingKey;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.QueueInformation;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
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

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"test", "test-rabbit"})
@TestPropertySource(properties = {
        "knowflow.processing.transport=rabbit",
        "spring.datasource.url=jdbc:postgresql://localhost:5432/knowflow_rabbit_test"
})
class RabbitDocumentPipelineIntegrationTest {

    private static final String TENANT_HEADER = "X-Tenant-Id";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private RabbitTemplate rabbitTemplate;

    @Autowired
    private RabbitAdmin rabbitAdmin;

    @Autowired
    private DocumentTaskMapper taskMapper;

    @BeforeEach
    void purgeQueues() {
        rabbitAdmin.purgeQueue(DocumentTaskQueue.PROCESS, true);
        rabbitAdmin.purgeQueue(DocumentTaskQueue.DEAD, true);
    }

    @AfterEach
    void cleanup() {
        jdbcTemplate.update("""
                DELETE FROM sys_refresh_token
                WHERE user_id IN (SELECT id FROM sys_user WHERE username LIKE 'p8_%')
                """);
        jdbcTemplate.update("""
                DELETE FROM sys_tenant
                WHERE owner_user_id IN (SELECT id FROM sys_user WHERE username LIKE 'p8_%')
                """);
        jdbcTemplate.update("DELETE FROM sys_user WHERE username LIKE 'p8_%'");
        FileSystemUtils.deleteRecursively(Path.of("target/test-uploads").toFile());
        rabbitAdmin.purgeQueue(DocumentTaskQueue.PROCESS, true);
        rabbitAdmin.purgeQueue(DocumentTaskQueue.DEAD, true);
    }

    @Test
    void txtUploadCompletesThroughRabbitAndPublishesTask() throws Exception {
        Fixture fixture = fixture();
        DocumentFixture document = upload(
                fixture, "rabbit.txt", "text/plain",
                "RabbitMQ document pipeline ".repeat(80).getBytes(StandardCharsets.UTF_8)
        );

        waitForStatus(fixture, document.documentId(), "COMPLETED", 30_000);
        Map<String, Object> task = taskRow(document.documentId(), fixture.tenantId());

        assertThat(task.get("status")).isEqualTo("COMPLETED");
        assertThat(((Number) task.get("attempts")).intValue()).isGreaterThanOrEqualTo(1);
        assertThat(task.get("published_at")).isNotNull();
        assertThat(((Number) task.get("lock_version")).longValue()).isGreaterThanOrEqualTo(1);
        assertThat(chunkCount(document.documentId(), fixture.tenantId())).isPositive();
        assertThat(embeddedCount(document.documentId(), fixture.tenantId()))
                .isEqualTo(chunkCount(document.documentId(), fixture.tenantId()));
    }

    @Test
    void pdfAndDocxUploadCompleteThroughRabbit() throws Exception {
        Fixture fixture = fixture();
        DocumentFixture pdf = upload(
                fixture, "rabbit.pdf", "application/pdf", validPdf()
        );
        DocumentFixture docx = upload(
                fixture, "rabbit.docx",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                validDocx()
        );

        waitForStatus(fixture, pdf.documentId(), "COMPLETED", 30_000);
        waitForStatus(fixture, docx.documentId(), "COMPLETED", 30_000);

        assertThat(chunkCount(pdf.documentId(), fixture.tenantId())).isPositive();
        assertThat(chunkCount(docx.documentId(), fixture.tenantId())).isPositive();
        assertThat(taskRow(pdf.documentId(), fixture.tenantId()).get("status"))
                .isEqualTo("COMPLETED");
        assertThat(taskRow(docx.documentId(), fixture.tenantId()).get("status"))
                .isEqualTo("COMPLETED");
    }

    @Test
    void duplicateMessageDoesNotGenerateDuplicateVectors() throws Exception {
        Fixture fixture = fixture();
        DocumentFixture document = upload(
                fixture, "duplicate.txt", "text/plain",
                "Idempotent chunk generation ".repeat(80).getBytes(StandardCharsets.UTF_8)
        );
        waitForStatus(fixture, document.documentId(), "COMPLETED", 30_000);
        long before = chunkCount(document.documentId(), fixture.tenantId());

        Map<String, Object> task = taskRow(document.documentId(), fixture.tenantId());
        DocumentTaskMessage message = new DocumentTaskMessage(
                UUID.randomUUID(),
                ((Number) task.get("id")).longValue(),
                fixture.tenantId(),
                document.documentId(),
                document.knowledgeBaseId(),
                DocumentTaskType.PROCESS,
                "duplicate-test",
                OffsetDateTime.now()
        );
        rabbitTemplate.convertAndSend(
                DocumentTaskExchange.NAME,
                DocumentTaskRoutingKey.PROCESS,
                message
        );
        Thread.sleep(1200);

        assertThat(chunkCount(document.documentId(), fixture.tenantId())).isEqualTo(before);
        assertThat(taskRow(document.documentId(), fixture.tenantId()).get("status"))
                .isEqualTo("COMPLETED");
        assertThat(((Number) taskRow(
                document.documentId(), fixture.tenantId()
        ).get("attempts")).intValue()).isEqualTo(1);
    }

    @Test
    void invalidPdfExhaustsBusinessRetriesAndDeadLetters() throws Exception {
        Fixture fixture = fixture();
        DocumentFixture document = upload(
                fixture, "broken.pdf", "application/pdf",
                "this is not a real pdf".getBytes(StandardCharsets.UTF_8)
        );

        waitForStatus(fixture, document.documentId(), "FAILED", 40_000);
        Map<String, Object> task = taskRow(document.documentId(), fixture.tenantId());
        assertThat(task.get("status")).isEqualTo("FAILED");
        assertThat(((Number) task.get("attempts")).intValue()).isEqualTo(2);
        assertThat(deadLetterCount()).isGreaterThanOrEqualTo(1);
    }

    @Test
    void forgedCrossTenantMessageIsRejectedWithoutChangingTask() throws Exception {
        Fixture ownerA = fixture();
        Fixture ownerB = fixture();
        DocumentFixture documentA = upload(
                ownerA, "forged.txt", "text/plain",
                "Cross tenant forged message test ".repeat(20)
                        .getBytes(StandardCharsets.UTF_8)
        );
        waitForStatus(ownerA, documentA.documentId(), "COMPLETED", 30_000);
        long taskId = waitForTaskId(documentA.documentId(), ownerA.tenantId());
        // Keep a real, valid task record but make it ineligible for the real
        // Dispatcher so the forged message is the only delivery in this test.
        jdbcTemplate.update("""
                UPDATE document_task
                SET status = 'PENDING',
                    published_at = now(),
                    next_publish_at = now() + interval '1 hour',
                    attempts = 0,
                    locked_by = NULL,
                    locked_at = NULL
                WHERE id = ?
                """, taskId);
        rabbitAdmin.purgeQueue(DocumentTaskQueue.PROCESS, true);

        DocumentTaskMessage forged = new DocumentTaskMessage(
                UUID.randomUUID(),
                taskId,
                ownerB.tenantId(),
                documentA.documentId(),
                documentA.knowledgeBaseId(),
                DocumentTaskType.PROCESS,
                "forged-test",
                OffsetDateTime.now()
        );
        rabbitTemplate.convertAndSend(
                DocumentTaskExchange.NAME,
                DocumentTaskRoutingKey.PROCESS,
                forged
        );
        Thread.sleep(1000);

        Map<String, Object> task = taskRow(documentA.documentId(), ownerA.tenantId());
        assertThat(task.get("status")).isEqualTo("PENDING");
        assertThat(task.get("attempts")).isEqualTo(0);
        assertThat(deadLetterCount()).isGreaterThanOrEqualTo(1);
    }

    @Test
    void malformedMessageIsDeadLetteredWithoutCreatingWork() throws Exception {
        Message malformed = MessageBuilder
                .withBody("this-is-not-a-document-task".getBytes(StandardCharsets.UTF_8))
                .setContentType("application/json")
                .build();
        rabbitTemplate.send(
                DocumentTaskExchange.NAME,
                DocumentTaskRoutingKey.PROCESS,
                malformed
        );

        long deadline = System.currentTimeMillis() + 5_000;
        while (System.currentTimeMillis() < deadline && deadLetterCount() == 0) {
            Thread.sleep(100);
        }
        assertThat(deadLetterCount()).isGreaterThanOrEqualTo(1);
    }

    @Test
    void staleProcessingTaskIsRecoveredAndRepublished() throws Exception {
        Fixture fixture = fixture();
        DocumentFixture document = upload(
                fixture, "stale.txt", "text/plain",
                "Stale task recovery ".repeat(80).getBytes(StandardCharsets.UTF_8)
        );
        long taskId = waitForTaskId(document.documentId(), fixture.tenantId());
        jdbcTemplate.update("""
                UPDATE document_task
                SET status = 'PROCESSING',
                    locked_by = 'dead-worker',
                    locked_at = now() - interval '1 hour',
                    published_at = now(),
                    next_publish_at = now() + interval '1 hour'
                WHERE id = ?
                """, taskId);

        waitForStatus(fixture, document.documentId(), "COMPLETED", 30_000);
        Map<String, Object> task = taskRow(document.documentId(), fixture.tenantId());
        assertThat(task.get("status")).isEqualTo("COMPLETED");
        assertThat(((Number) task.get("lock_version")).longValue()).isGreaterThanOrEqualTo(2);
        assertThat(chunkCount(document.documentId(), fixture.tenantId())).isPositive();
    }

    private Fixture fixture() throws Exception {
        JsonNode owner = register();
        long tenantId = owner.path("workspaces").path(0).path("id").asLong();
        long kbId = createKb(owner, tenantId);
        return new Fixture(owner, tenantId, kbId);
    }

    private DocumentFixture upload(
            Fixture fixture,
            String fileName,
            String contentType,
            byte[] content
    ) throws Exception {
        MvcResult result = mockMvc.perform(multipart(
                                "/api/v1/knowledge-bases/" + fixture.knowledgeBaseId()
                                        + "/documents"
                        )
                        .file(new MockMultipartFile("file", fileName, contentType, content))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer "
                                + fixture.owner().path("accessToken").asText())
                        .header(TENANT_HEADER, fixture.tenantId()))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode data = objectMapper.readTree(result.getResponse().getContentAsString())
                .path("data");
        return new DocumentFixture(
                data.path("id").asLong(), fixture.knowledgeBaseId()
        );
    }

    private JsonNode waitForStatus(
            Fixture fixture,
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
                                    + fixture.owner().path("accessToken").asText())
                            .header(TENANT_HEADER, fixture.tenantId()))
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

    private long waitForTaskId(long documentId, long tenantId) throws Exception {
        long deadline = System.currentTimeMillis() + 10_000;
        while (System.currentTimeMillis() < deadline) {
            Long id = jdbcTemplate.queryForObject("""
                    SELECT id FROM document_task
                    WHERE document_id = ? AND tenant_id = ?
                    ORDER BY id DESC LIMIT 1
                    """, Long.class, documentId, tenantId);
            if (id != null) {
                return id;
            }
            Thread.sleep(100);
        }
        throw new AssertionError("task was not created for document " + documentId);
    }

    private Map<String, Object> taskRow(long documentId, long tenantId) {
        return jdbcTemplate.queryForMap("""
                SELECT id, status, attempts, published_at, publish_attempts, lock_version
                FROM document_task
                WHERE document_id = ? AND tenant_id = ?
                ORDER BY id DESC LIMIT 1
                """, documentId, tenantId);
    }

    private long chunkCount(long documentId, long tenantId) {
        Long count = jdbcTemplate.queryForObject("""
                SELECT count(*) FROM document_chunk
                WHERE document_id = ? AND tenant_id = ?
                """, Long.class, documentId, tenantId);
        return count == null ? 0 : count;
    }

    private long embeddedCount(long documentId, long tenantId) {
        Long count = jdbcTemplate.queryForObject("""
                SELECT count(*) FROM document_chunk
                WHERE document_id = ? AND tenant_id = ? AND embedding IS NOT NULL
                """, Long.class, documentId, tenantId);
        return count == null ? 0 : count;
    }

    private long deadLetterCount() {
        QueueInformation info = rabbitAdmin.getQueueInfo(DocumentTaskQueue.DEAD);
        return info == null ? 0 : info.getMessageCount();
    }

    private long createKb(JsonNode owner, long tenantId) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/knowledge-bases")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer "
                                + owner.path("accessToken").asText())
                        .header(TENANT_HEADER, tenantId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Rabbit Pipeline KB",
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
        String username = "p8_" + UUID.randomUUID().toString().substring(0, 8);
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
        return objectMapper.readTree(result.getResponse().getContentAsString())
                .path("data");
    }

    private byte[] validPdf() throws Exception {
        try (PDDocument document = new PDDocument();
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            PDPage page = new PDPage();
            document.addPage(page);
            try (PDPageContentStream stream = new PDPageContentStream(document, page)) {
                stream.beginText();
                stream.setFont(
                        new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12
                );
                stream.newLineAtOffset(50, 700);
                stream.showText("RabbitMQ PDF document pipeline test content.");
                stream.endText();
            }
            document.save(output);
            return output.toByteArray();
        }
    }

    private byte[] validDocx() throws Exception {
        try (XWPFDocument document = new XWPFDocument();
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            document.createParagraph()
                    .createRun()
                    .setText("RabbitMQ DOCX document pipeline test content.");
            document.write(output);
            return output.toByteArray();
        }
    }

    private record Fixture(JsonNode owner, long tenantId, long knowledgeBaseId) {
    }

    private record DocumentFixture(long documentId, long knowledgeBaseId) {
    }
}
