package com.knowflow.department;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.knowflow.tenant.entity.SysTenantMember;
import com.knowflow.tenant.enums.MemberStatus;
import com.knowflow.tenant.enums.TenantRole;
import com.knowflow.tenant.mapper.SysTenantMemberMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class DepartmentAclIntegrationTest {

    private static final String TENANT_HEADER = "X-Tenant-Id";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private SysTenantMemberMapper memberMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @AfterEach
    void cleanup() {
        jdbcTemplate.update("""
                DELETE FROM sys_refresh_token
                WHERE user_id IN (SELECT id FROM sys_user WHERE username LIKE 'p72dept_%')
                """);
        jdbcTemplate.update("""
                DELETE FROM sys_tenant
                WHERE owner_user_id IN (SELECT id FROM sys_user WHERE username LIKE 'p72dept_%')
                """);
        jdbcTemplate.update("DELETE FROM sys_user WHERE username LIKE 'p72dept_%'");
    }

    @Test
    void departmentVisibilityAndMemberAssignmentAreEnforced() throws Exception {
        JsonNode owner = register();
        JsonNode memberA = register();
        JsonNode memberB = register();
        long tenantId = owner.path("workspaces").path(0).path("id").asLong();
        long rowA = addMember(tenantId, memberA.path("userInfo").path("id").asLong());
        long rowB = addMember(tenantId, memberB.path("userInfo").path("id").asLong());

        long departmentA = createDepartment(owner, tenantId, "Dept A");
        long departmentB = createDepartment(owner, tenantId, "Dept B");
        assignDepartment(owner, tenantId, rowA, departmentA);
        assignDepartment(owner, tenantId, rowB, departmentB);

        long kbId = createDepartmentKnowledgeBase(
                owner, tenantId, departmentA
        );

        mockMvc.perform(get("/api/v1/knowledge-bases/" + kbId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer "
                                + memberA.path("accessToken").asText())
                        .header(TENANT_HEADER, tenantId))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/knowledge-bases")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer "
                                + memberA.path("accessToken").asText())
                        .header(TENANT_HEADER, tenantId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1));
        mockMvc.perform(get("/api/v1/knowledge-bases/" + kbId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer "
                                + memberB.path("accessToken").asText())
                        .header(TENANT_HEADER, tenantId))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/knowledge-bases")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer "
                                + memberB.path("accessToken").asText())
                        .header(TENANT_HEADER, tenantId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(0));

        mockMvc.perform(put("/api/v1/tenants/members/" + rowA + "/department")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer "
                                + owner.path("accessToken").asText())
                        .header(TENANT_HEADER, tenantId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "departmentId", departmentA
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.departmentId").value(departmentA));
    }

    @Test
    void memberCannotAssignDepartmentsAndCrossTenantDepartmentIsRejected() throws Exception {
        JsonNode owner = register();
        JsonNode member = register();
        JsonNode other = register();
        long tenantId = owner.path("workspaces").path(0).path("id").asLong();
        long row = addMember(tenantId, member.path("userInfo").path("id").asLong());
        long department = createDepartment(owner, tenantId, "Ops");
        long otherDepartment = createDepartment(
                other,
                other.path("workspaces").path(0).path("id").asLong(),
                "Other"
        );

        mockMvc.perform(put("/api/v1/tenants/members/" + row + "/department")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer "
                                + member.path("accessToken").asText())
                        .header(TENANT_HEADER, tenantId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "departmentId", department
                        ))))
                .andExpect(status().isForbidden());

        mockMvc.perform(put("/api/v1/tenants/members/" + row + "/department")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer "
                                + owner.path("accessToken").asText())
                        .header(TENANT_HEADER, tenantId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "departmentId", otherDepartment
                        ))))
                .andExpect(status().isBadRequest());
    }

    private long createDepartment(JsonNode owner, long tenantId, String name) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/tenants/departments")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer "
                                + owner.path("accessToken").asText())
                        .header(TENANT_HEADER, tenantId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", name
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString())
                .path("data").path("id").asLong();
    }

    private void assignDepartment(
            JsonNode owner,
            long tenantId,
            long memberId,
            long departmentId
    ) throws Exception {
        mockMvc.perform(put("/api/v1/tenants/members/" + memberId + "/department")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer "
                                + owner.path("accessToken").asText())
                        .header(TENANT_HEADER, tenantId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "departmentId", departmentId
                        ))))
                .andExpect(status().isOk());
    }

    private long createDepartmentKnowledgeBase(
            JsonNode owner,
            long tenantId,
            long departmentId
    ) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/knowledge-bases")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer "
                                + owner.path("accessToken").asText())
                        .header(TENANT_HEADER, tenantId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Department KB",
                                "description", "department acl",
                                "visibility", "DEPARTMENT",
                                "departmentIds", List.of(departmentId),
                                "chunkSize", 512,
                                "chunkOverlap", 64
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString())
                .path("data").path("id").asLong();
    }

    private long addMember(long tenantId, long userId) {
        SysTenantMember member = new SysTenantMember();
        member.setTenantId(tenantId);
        member.setUserId(userId);
        member.setRole(TenantRole.MEMBER);
        member.setStatus(MemberStatus.ACTIVE);
        member.setJoinedAt(OffsetDateTime.now());
        memberMapper.insert(member);
        return member.getId();
    }

    private JsonNode register() throws Exception {
        String username = "p72dept_" + UUID.randomUUID().toString().substring(0, 8);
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
