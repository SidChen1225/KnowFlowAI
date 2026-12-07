package com.knowflow.department;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.knowflow.tenant.entity.SysTenantMember;
import com.knowflow.tenant.enums.MemberStatus;
import com.knowflow.tenant.enums.TenantRole;
import com.knowflow.tenant.mapper.SysTenantMemberMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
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
import java.time.OffsetDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class DepartmentAclSecurityIntegrationTest {

    private static final String TENANT_HEADER = "X-Tenant-Id";
    private static final String PREFIX = "p743acl_";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private SysTenantMemberMapper memberMapper;

    private JsonNode owner;
    private JsonNode admin;
    private JsonNode km;
    private JsonNode userA;
    private JsonNode userB;
    private JsonNode userC;
    private long tenantId;
    private long deptA;
    private long deptB;
    private long deptC;
    private long kbAll;
    private long kbA;
    private long kbB;
    private long kbAb;
    private long docAll;
    private long docA;
    private long docB;
    private long docAb;

    @BeforeEach
    void setUp() throws Exception {
        owner = register();
        admin = register();
        km = register();
        userA = register();
        userB = register();
        userC = register();
        tenantId = owner.path("workspaces").path(0).path("id").asLong();

        deptA = createDepartment("Department A");
        deptB = createDepartment("Department B");
        deptC = createDepartment("Department C");

        addMember(admin, TenantRole.ADMIN, null);
        addMember(km, TenantRole.KNOWLEDGE_MANAGER, deptA);
        addMember(userA, TenantRole.MEMBER, deptA);
        addMember(userB, TenantRole.MEMBER, deptB);
        addMember(userC, TenantRole.MEMBER, deptC);

        kbAll = createKb("ACL KB ALL", "ALL", List.of());
        kbA = createKb("ACL KB A", "DEPARTMENT", List.of(deptA));
        kbB = createKb("ACL KB B", "DEPARTMENT", List.of(deptB));
        kbAb = createKb("ACL KB AB", "DEPARTMENT", List.of(deptA, deptB));

        docAll = uploadAndWait(kbAll, "acl-all.txt");
        docA = uploadAndWait(kbA, "acl-a.txt");
        docB = uploadAndWait(kbB, "acl-b.txt");
        docAb = uploadAndWait(kbAb, "acl-ab.txt");
    }

    @AfterEach
    void cleanup() {
        jdbcTemplate.update("""
                DELETE FROM sys_refresh_token
                WHERE user_id IN (SELECT id FROM sys_user WHERE username LIKE 'p743acl_%')
                """);
        jdbcTemplate.update("""
                DELETE FROM sys_tenant
                WHERE owner_user_id IN (SELECT id FROM sys_user WHERE username LIKE 'p743acl_%')
                """);
        jdbcTemplate.update("DELETE FROM sys_user WHERE username LIKE 'p743acl_%'");
        FileSystemUtils.deleteRecursively(Path.of("target/test-uploads").toFile());
    }

    @Test
    void knowledgeBaseListAndDetailRespectDepartmentAcl() throws Exception {
        assertThat(kbNames(userA)).containsExactlyInAnyOrder("ACL KB ALL", "ACL KB A", "ACL KB AB");
        assertThat(kbNames(userB)).containsExactlyInAnyOrder("ACL KB ALL", "ACL KB B", "ACL KB AB");
        assertThat(kbNames(userC)).containsExactly("ACL KB ALL");

        assertThat(kbNames(admin)).containsExactlyInAnyOrder(
                "ACL KB ALL", "ACL KB A", "ACL KB B", "ACL KB AB"
        );
        assertThat(kbNames(owner)).containsExactlyInAnyOrder(
                "ACL KB ALL", "ACL KB A", "ACL KB B", "ACL KB AB"
        );
        assertThat(kbNames(km)).containsExactlyInAnyOrder(
                "ACL KB ALL", "ACL KB A", "ACL KB AB"
        );

        expectKbDetail(userA, kbB, 403);
        expectKbDetail(userB, kbA, 403);
        expectKbDetail(userC, kbAb, 403);
        expectKbDetail(userA, kbA, 200);
        expectKbDetail(admin, kbB, 200);
        expectKbDetail(km, kbB, 403);
    }

    @Test
    void documentEndpointsInheritKnowledgeBaseAcl() throws Exception {
        expectDocument(userA, docA, 200);
        expectDocument(userA, docB, 403);
        expectDocument(userB, docB, 200);
        expectDocument(userB, docA, 403);
        expectDocument(userC, docA, 403);
        expectDocument(userC, docAb, 403);
        expectDocument(admin, docB, 200);

        expectDocumentStatus(userA, docB, 403);
        expectDocumentList(userA, kbA, 200);
        expectDocumentList(userA, kbB, 403);
        expectDocumentList(km, kbB, 403);

        // KM can manage documents, but only inside readable knowledge bases.
        mockMvc.perform(multipart("/api/v1/knowledge-bases/" + kbB + "/documents")
                        .file(new MockMultipartFile(
                                "file", "forged.txt", "text/plain",
                                "forged".getBytes(StandardCharsets.UTF_8)
                        ))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token(km))
                        .header(TENANT_HEADER, tenantId))
                .andExpect(status().isForbidden());
        deleteKb(km, kbB, 403);
        mockMvc.perform(delete("/api/v1/documents/" + docB)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token(km))
                        .header(TENANT_HEADER, tenantId))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/documents/" + docB + "/retry")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token(km))
                        .header(TENANT_HEADER, tenantId))
                .andExpect(status().isForbidden());

        updateKb(km, kbB, 403);
        updateKb(admin, kbB, 200);
        mockMvc.perform(post("/api/v1/knowledge-bases")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token(userA))
                        .header(TENANT_HEADER, tenantId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Forbidden KB",
                                "visibility", "ALL"
                        ))))
                .andExpect(status().isForbidden());
    }

    @Test
    void ragRetrievalOnlyUsesReadableKnowledgeBasesAndCitations() throws Exception {
        CitationSet citationsA = citations(chat(userA, null, "aclmarker"));
        assertThat(citationsA.kbIds).containsExactlyInAnyOrder(kbAll, kbA, kbAb);
        assertThat(citationsA.kbIds).doesNotContain(kbB);

        CitationSet citationsB = citations(chat(userB, null, "aclmarker"));
        assertThat(citationsB.kbIds).containsExactlyInAnyOrder(kbAll, kbB, kbAb);
        assertThat(citationsB.kbIds).doesNotContain(kbA);

        CitationSet citationsC = citations(chat(userC, null, "aclmarker"));
        assertThat(citationsC.kbIds).containsExactly(kbAll);

        // Explicit unauthorized knowledgeBaseId must fail, not be silently filtered.
        mockMvc.perform(post("/api/v1/chat/stream")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token(userA))
                        .header(TENANT_HEADER, tenantId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "question", "aclmarker",
                                "kbIds", List.of(kbB)
                        ))))
                .andExpect(status().isForbidden());

        // An explicit empty list must not mean "all readable".
        mockMvc.perform(post("/api/v1/chat/stream")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token(userA))
                        .header(TENANT_HEADER, tenantId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "question", "aclmarker",
                                "kbIds", List.of()
                        ))))
                .andExpect(status().isBadRequest());
    }

    @Test
    void apiKeyDoesNotInheritDepartmentOrManagementPermissions() throws Exception {
        String key = createApiKey("ACL API Key", List.of("chat:use", "knowledge:read"));
        MvcResult apiKeyList = mockMvc.perform(get("/api/v1/knowledge-bases")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + key))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode apiKeyRecords = objectMapper.readTree(
                apiKeyList.getResponse().getContentAsString()
        ).path("data").path("records");
        Set<String> apiKeyNames = new HashSet<>();
        apiKeyRecords.forEach(record -> apiKeyNames.add(record.path("name").asText()));
        assertThat(apiKeyNames).containsExactly("ACL KB ALL");

        mockMvc.perform(get("/api/v1/knowledge-bases/" + kbA)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + key))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/documents/" + docA)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + key))
                .andExpect(status().isForbidden());

        CitationSet citations = citations(chatApiKey(key, "aclmarker"));
        assertThat(citations.kbIds).containsExactly(kbAll);
    }

    @Test
    void crossTenantSameNamesAndIdsDoNotLeak() throws Exception {
        JsonNode otherOwner = register();
        long otherTenant = otherOwner.path("workspaces").path(0).path("id").asLong();
        long otherDept = createDepartment(otherOwner, otherTenant, "Department A");
        long otherKb = createKb(otherOwner, otherTenant, "ACL KB A", "DEPARTMENT", List.of(otherDept));
        long otherDoc = uploadAndWait(otherOwner, otherTenant, otherKb, "other-acl.txt");

        mockMvc.perform(get("/api/v1/knowledge-bases/" + otherKb)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token(userA))
                        .header(TENANT_HEADER, tenantId))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/documents/" + otherDoc)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token(userA))
                        .header(TENANT_HEADER, tenantId))
                .andExpect(status().isNotFound());

        mockMvc.perform(post("/api/v1/chat/stream")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token(userA))
                        .header(TENANT_HEADER, tenantId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "question", "aclmarker",
                                "kbIds", List.of(otherKb)
                        ))))
                .andExpect(status().isForbidden());

        String otherKey = createApiKey(otherOwner, otherTenant, "Other Key");
        mockMvc.perform(get("/api/v1/knowledge-bases")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + otherKey)
                        .header(TENANT_HEADER, tenantId))
                .andExpect(status().isForbidden());
    }

    private Set<String> kbNames(JsonNode user) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/v1/knowledge-bases")
                        .param("size", "20")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token(user))
                        .header(TENANT_HEADER, tenantId))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode records = objectMapper.readTree(result.getResponse().getContentAsString())
                .path("data").path("records");
        Set<String> names = new HashSet<>();
        records.forEach(record -> names.add(record.path("name").asText()));
        return names;
    }

    private void expectKbDetail(JsonNode user, long kbId, int status) throws Exception {
        mockMvc.perform(get("/api/v1/knowledge-bases/" + kbId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token(user))
                        .header(TENANT_HEADER, tenantId))
                .andExpect(status().is(status));
    }

    private void expectDocument(JsonNode user, long documentId, int status) throws Exception {
        mockMvc.perform(get("/api/v1/documents/" + documentId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token(user))
                        .header(TENANT_HEADER, tenantId))
                .andExpect(status().is(status));
    }

    private void expectDocumentList(JsonNode user, long kbId, int status) throws Exception {
        mockMvc.perform(get("/api/v1/knowledge-bases/" + kbId + "/documents")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token(user))
                        .header(TENANT_HEADER, tenantId))
                .andExpect(status().is(status));
    }

    private void expectDocumentStatus(JsonNode user, long documentId, int status) throws Exception {
        mockMvc.perform(get("/api/v1/documents/" + documentId + "/status")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token(user))
                        .header(TENANT_HEADER, tenantId))
                .andExpect(status().is(status));
    }

    private void deleteKb(JsonNode user, long kbId, int status) throws Exception {
        mockMvc.perform(delete("/api/v1/knowledge-bases/" + kbId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token(user))
                        .header(TENANT_HEADER, tenantId))
                .andExpect(status().is(status));
    }

    private void updateKb(JsonNode user, long kbId, int status) throws Exception {
        mockMvc.perform(put("/api/v1/knowledge-bases/" + kbId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token(user))
                        .header(TENANT_HEADER, tenantId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "ACL KB B",
                                "visibility", "DEPARTMENT",
                                "departmentIds", List.of(deptB)
                        ))))
                .andExpect(status().is(status));
    }

    private String chat(JsonNode user, List<Long> kbIds, String question) throws Exception {
        Map<String, Object> body = new java.util.HashMap<>();
        body.put("question", question);
        if (kbIds != null) {
            body.put("kbIds", kbIds);
        }
        MvcResult initial = mockMvc.perform(post("/api/v1/chat/stream")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token(user))
                        .header(TENANT_HEADER, tenantId)
                        .accept(MediaType.TEXT_EVENT_STREAM)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(request().asyncStarted())
                .andReturn();
        return mockMvc.perform(asyncDispatch(initial))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private String chatApiKey(String key, String question) throws Exception {
        MvcResult initial = mockMvc.perform(post("/api/v1/chat/stream")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + key)
                        .accept(MediaType.TEXT_EVENT_STREAM)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("question", question))))
                .andExpect(request().asyncStarted())
                .andReturn();
        return mockMvc.perform(asyncDispatch(initial))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private CitationSet citations(String sse) throws Exception {
        String marker = "event: citations";
        int event = sse.indexOf(marker);
        int dataStart = sse.indexOf("data: ", event) + "data: ".length();
        int dataEnd = sse.indexOf("\n\n", dataStart);
        JsonNode array = objectMapper.readTree(sse.substring(dataStart, dataEnd));
        Set<Long> ids = new HashSet<>();
        Set<String> names = new HashSet<>();
        array.forEach(citation -> {
            ids.add(citation.path("knowledgeBaseId").asLong());
            names.add(citation.path("kbName").asText());
        });
        return new CitationSet(ids, names);
    }

    private long createDepartment(String name) throws Exception {
        return createDepartment(owner, tenantId, name);
    }

    private long createDepartment(JsonNode actor, long tenant, String name) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/tenants/departments")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token(actor))
                        .header(TENANT_HEADER, tenant)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("name", name))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString())
                .path("data").path("id").asLong();
    }

    private long createKb(String name, String visibility, List<Long> departments) throws Exception {
        return createKb(owner, tenantId, name, visibility, departments);
    }

    private long createKb(
            JsonNode actor,
            long tenant,
            String name,
            String visibility,
            List<Long> departments
    ) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/knowledge-bases")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token(actor))
                        .header(TENANT_HEADER, tenant)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", name,
                                "visibility", visibility,
                                "departmentIds", departments
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString())
                .path("data").path("id").asLong();
    }

    private long uploadAndWait(long kbId, String fileName) throws Exception {
        return uploadAndWait(owner, tenantId, kbId, fileName);
    }

    private long uploadAndWait(JsonNode actor, long tenant, long kbId, String fileName)
            throws Exception {
        String text = "aclmarker " + fileName + " common retrieval content. ".repeat(20);
        MvcResult upload = mockMvc.perform(multipart(
                                "/api/v1/knowledge-bases/" + kbId + "/documents"
                        )
                        .file(new MockMultipartFile(
                                "file", fileName, "text/plain",
                                text.getBytes(StandardCharsets.UTF_8)
                        ))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token(actor))
                        .header(TENANT_HEADER, tenant))
                .andExpect(status().isOk())
                .andReturn();
        long id = objectMapper.readTree(upload.getResponse().getContentAsString())
                .path("data").path("id").asLong();
        long deadline = System.currentTimeMillis() + 20_000;
        while (System.currentTimeMillis() < deadline) {
            MvcResult status = mockMvc.perform(get("/api/v1/documents/" + id + "/status")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + token(actor))
                            .header(TENANT_HEADER, tenant))
                    .andExpect(status().isOk())
                    .andReturn();
            JsonNode data = objectMapper.readTree(status.getResponse().getContentAsString()).path("data");
            if ("COMPLETED".equals(data.path("status").asText())) {
                return id;
            }
            Thread.sleep(100);
        }
        throw new AssertionError("document did not complete: " + fileName);
    }

    private String createApiKey(String name, List<String> scopes) throws Exception {
        return createApiKey(owner, tenantId, name, scopes);
    }

    private String createApiKey(JsonNode actor, long tenant, String name) throws Exception {
        return createApiKey(actor, tenant, name, List.of("chat:use", "knowledge:read"));
    }

    private String createApiKey(JsonNode actor, long tenant, String name, List<String> scopes)
            throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/settings/api-keys")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token(actor))
                        .header(TENANT_HEADER, tenant)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", name,
                                "scopes", scopes
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString())
                .path("data").path("secret").asText();
    }

    private long addMember(JsonNode user, TenantRole role, Long departmentId) {
        SysTenantMember member = new SysTenantMember();
        member.setTenantId(tenantId);
        member.setUserId(user.path("userInfo").path("id").asLong());
        member.setRole(role);
        member.setStatus(MemberStatus.ACTIVE);
        member.setDepartmentId(departmentId);
        member.setJoinedAt(OffsetDateTime.now());
        memberMapper.insert(member);
        return member.getId();
    }

    private String token(JsonNode user) {
        return user.path("accessToken").asText();
    }

    private JsonNode register() throws Exception {
        String username = PREFIX + UUID.randomUUID().toString().substring(0, 8);
        MvcResult result = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "username", username,
                                "email", username + "@example.com",
                                "password", "Test123456"
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).path("data");
    }

    private record CitationSet(Set<Long> kbIds, Set<String> kbNames) {
    }
}
