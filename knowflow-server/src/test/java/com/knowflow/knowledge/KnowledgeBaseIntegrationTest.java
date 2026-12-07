package com.knowflow.knowledge;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.knowflow.tenant.entity.SysDepartment;
import com.knowflow.tenant.entity.SysTenantMember;
import com.knowflow.tenant.enums.DepartmentStatus;
import com.knowflow.tenant.enums.MemberStatus;
import com.knowflow.tenant.enums.TenantRole;
import com.knowflow.tenant.mapper.SysDepartmentMapper;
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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class KnowledgeBaseIntegrationTest {

    private static final String TENANT_HEADER = "X-Tenant-Id";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private SysTenantMemberMapper memberMapper;

    @Autowired
    private SysDepartmentMapper departmentMapper;

    @Test
    void allVisibilityIsReadableByMemberAndAdminVisibilityIsNot() throws Exception {
        JsonNode owner = register();
        JsonNode member = register();
        long tenantId = owner.path("workspaces").path(0).path("id").asLong();
        long memberId = member.path("userInfo").path("id").asLong();
        addMember(tenantId, memberId, TenantRole.MEMBER, null);

        long allId = createKb(owner, tenantId, "All KB", "ALL", List.of());
        long adminId = createKb(owner, tenantId, "Admin KB", "ADMIN", List.of());

        String memberAccess = member.path("accessToken").asText();
        mockMvc.perform(get("/api/v1/knowledge-bases/" + allId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + memberAccess)
                        .header(TENANT_HEADER, tenantId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("All KB"));

        mockMvc.perform(get("/api/v1/knowledge-bases/" + adminId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + memberAccess)
                        .header(TENANT_HEADER, tenantId))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));

        JsonNode list = listKbs(memberAccess, tenantId);
        List<String> names = new ArrayList<>();
        list.path("records").forEach(item -> names.add(item.path("name").asText()));
        assertThat(names).contains("All KB").doesNotContain("Admin KB");
    }

    @Test
    void departmentVisibilityUsesMemberDepartmentAcl() throws Exception {
        JsonNode owner = register();
        JsonNode memberWithDept = register();
        JsonNode memberWithoutDept = register();
        long tenantId = owner.path("workspaces").path(0).path("id").asLong();
        long departmentId = createDepartment(tenantId, "Engineering");
        addMember(
                tenantId,
                memberWithDept.path("userInfo").path("id").asLong(),
                TenantRole.MEMBER,
                departmentId
        );
        addMember(
                tenantId,
                memberWithoutDept.path("userInfo").path("id").asLong(),
                TenantRole.MEMBER,
                null
        );

        long kbId = createKb(owner, tenantId, "Dept KB", "DEPARTMENT", List.of(departmentId));

        mockMvc.perform(get("/api/v1/knowledge-bases/" + kbId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer "
                                + memberWithDept.path("accessToken").asText())
                        .header(TENANT_HEADER, tenantId))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/knowledge-bases/" + kbId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer "
                                + memberWithoutDept.path("accessToken").asText())
                        .header(TENANT_HEADER, tenantId))
                .andExpect(status().isForbidden());
    }

    @Test
    void ownerCanCreateAndMemberCannotCreate() throws Exception {
        JsonNode owner = register();
        JsonNode member = register();
        long tenantId = owner.path("workspaces").path(0).path("id").asLong();
        addMember(
                tenantId,
                member.path("userInfo").path("id").asLong(),
                TenantRole.MEMBER,
                null
        );

        mockMvc.perform(post("/api/v1/knowledge-bases")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer "
                                + member.path("accessToken").asText())
                        .header(TENANT_HEADER, tenantId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Forbidden KB",
                                "visibility", "ALL"
                        ))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));

        long kbId = createKb(owner, tenantId, "Owner KB", "ALL", List.of());
        mockMvc.perform(post("/api/v1/knowledge-bases")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer "
                                + owner.path("accessToken").asText())
                        .header(TENANT_HEADER, tenantId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Owner KB",
                                "visibility", "ALL"
                        ))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(409));

        assertThat(kbId).isPositive();
    }

    @Test
    void crossTenantKnowledgeBaseIsNotAddressable() throws Exception {
        JsonNode ownerA = register();
        JsonNode ownerB = register();
        long tenantA = ownerA.path("workspaces").path(0).path("id").asLong();
        long tenantB = ownerB.path("workspaces").path(0).path("id").asLong();
        long kbB = createKb(ownerB, tenantB, "Tenant B KB", "ALL", List.of());

        mockMvc.perform(get("/api/v1/knowledge-bases/" + kbB)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer "
                                + ownerA.path("accessToken").asText())
                        .header(TENANT_HEADER, tenantA))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(404));

        mockMvc.perform(get("/api/v1/knowledge-bases/" + kbB)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer "
                                + ownerA.path("accessToken").asText())
                        .header(TENANT_HEADER, tenantB))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));
    }

    private long createKb(
            JsonNode owner,
            long tenantId,
            String name,
            String visibility,
            List<Long> departmentIds
    ) throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("name", name);
        body.put("description", "test");
        body.put("visibility", visibility);
        body.put("chunkSize", 256);
        body.put("chunkOverlap", 32);
        if (!departmentIds.isEmpty()) {
            body.put("departmentIds", departmentIds);
        }
        MvcResult result = mockMvc.perform(post("/api/v1/knowledge-bases")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer "
                                + owner.path("accessToken").asText())
                        .header(TENANT_HEADER, tenantId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString())
                .path("data").path("id").asLong();
    }

    private JsonNode listKbs(String access, long tenantId) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/v1/knowledge-bases")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + access)
                        .header(TENANT_HEADER, tenantId))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString())
                .path("data");
    }

    private long createDepartment(long tenantId, String name) {
        SysDepartment department = new SysDepartment();
        department.setTenantId(tenantId);
        department.setName(name);
        department.setSortOrder(0);
        department.setStatus(DepartmentStatus.ACTIVE);
        departmentMapper.insert(department);
        return department.getId();
    }

    private void addMember(long tenantId, long userId, TenantRole role, Long departmentId) {
        SysTenantMember member = new SysTenantMember();
        member.setTenantId(tenantId);
        member.setUserId(userId);
        member.setRole(role);
        member.setStatus(MemberStatus.ACTIVE);
        member.setDepartmentId(departmentId);
        member.setJoinedAt(OffsetDateTime.now());
        memberMapper.insert(member);
    }

    private JsonNode register() throws Exception {
        String username = "kb_" + UUID.randomUUID().toString().substring(0, 8);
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
