package com.knowflow.tenant;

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
import java.util.Map;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class DepartmentIntegrationTest {

    private static final String TENANT_HEADER = "X-Tenant-Id";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private SysTenantMemberMapper memberMapper;

    @Test
    void ownerCanCreateDepartmentsAndMemberCanReadThem() throws Exception {
        JsonNode owner = register();
        JsonNode member = register();
        long tenantId = owner.path("workspaces").path(0).path("id").asLong();
        String ownerAccess = owner.path("accessToken").asText();
        String memberAccess = member.path("accessToken").asText();
        addMember(tenantId, member.path("userInfo").path("id").asLong(), TenantRole.MEMBER);

        mockMvc.perform(get("/api/v1/tenants/departments")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAccess)
                        .header(TENANT_HEADER, tenantId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(0));

        MvcResult rootResult = mockMvc.perform(post("/api/v1/tenants/departments")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAccess)
                        .header(TENANT_HEADER, tenantId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Engineering",
                                "sortOrder", 1
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACTIVE"))
                .andReturn();
        long rootId = objectMapper.readTree(rootResult.getResponse().getContentAsString())
                .path("data").path("id").asLong();

        mockMvc.perform(post("/api/v1/tenants/departments")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAccess)
                        .header(TENANT_HEADER, tenantId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Platform",
                                "parentId", rootId,
                                "sortOrder", 2
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.parentId").value(rootId));

        mockMvc.perform(get("/api/v1/tenants/departments")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAccess)
                        .header(TENANT_HEADER, tenantId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2));

        mockMvc.perform(get("/api/v1/tenants/departments")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + memberAccess)
                        .header(TENANT_HEADER, tenantId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2));
    }

    @Test
    void memberCannotCreateAndDuplicateNameIsConflict() throws Exception {
        JsonNode owner = register();
        JsonNode member = register();
        long tenantId = owner.path("workspaces").path(0).path("id").asLong();
        String ownerAccess = owner.path("accessToken").asText();
        String memberAccess = member.path("accessToken").asText();
        addMember(tenantId, member.path("userInfo").path("id").asLong(), TenantRole.MEMBER);

        mockMvc.perform(post("/api/v1/tenants/departments")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAccess)
                        .header(TENANT_HEADER, tenantId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("name", "Sales"))))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/tenants/departments")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAccess)
                        .header(TENANT_HEADER, tenantId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("name", "Sales"))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(409));

        mockMvc.perform(post("/api/v1/tenants/departments")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + memberAccess)
                        .header(TENANT_HEADER, tenantId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("name", "Member Dept"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));
    }

    @Test
    void departmentEndpointsRequireTenantContext() throws Exception {
        JsonNode owner = register();
        String access = owner.path("accessToken").asText();

        mockMvc.perform(get("/api/v1/tenants/departments")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + access))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));

        mockMvc.perform(post("/api/v1/tenants/departments")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + access)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("name", "No Tenant"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));
    }

    private void addMember(long tenantId, long userId, TenantRole role) {
        SysTenantMember member = new SysTenantMember();
        member.setTenantId(tenantId);
        member.setUserId(userId);
        member.setRole(role);
        member.setStatus(MemberStatus.ACTIVE);
        member.setJoinedAt(OffsetDateTime.now());
        memberMapper.insert(member);
    }

    private JsonNode register() throws Exception {
        String username = "dep_" + UUID.randomUUID().toString().substring(0, 8);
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
