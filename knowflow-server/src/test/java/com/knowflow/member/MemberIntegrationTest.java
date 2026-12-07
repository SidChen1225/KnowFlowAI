package com.knowflow.member;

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

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class MemberIntegrationTest {

    private static final String TENANT_HEADER = "X-Tenant-Id";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private SysTenantMemberMapper memberMapper;

    @Test
    void memberListIsAvailableToMemberAndRequiresTenantContext() throws Exception {
        JsonNode owner = register();
        JsonNode member = register();
        long tenantId = owner.path("workspaces").path(0).path("id").asLong();
        long memberId = addMember(tenantId, member.path("userInfo").path("id").asLong(), TenantRole.MEMBER);

        mockMvc.perform(get("/api/v1/tenants/members")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + owner.path("accessToken").asText())
                        .header(TENANT_HEADER, tenantId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].role").exists());

        mockMvc.perform(get("/api/v1/tenants/members")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + member.path("accessToken").asText())
                        .header(TENANT_HEADER, tenantId))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/tenants/members")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + member.path("accessToken").asText()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));

        assertThat(memberId).isPositive();
    }

    @Test
    void ownerCanChangeRolesButAdminCannotManageOwnerOrPeer() throws Exception {
        JsonNode owner = register();
        JsonNode member = register();
        JsonNode admin = register();
        long tenantId = owner.path("workspaces").path(0).path("id").asLong();
        long memberId = addMember(tenantId, member.path("userInfo").path("id").asLong(), TenantRole.MEMBER);
        long adminId = addMember(tenantId, admin.path("userInfo").path("id").asLong(), TenantRole.ADMIN);
        long ownerMemberId = memberMapper.selectByTenantAndUser(
                tenantId, owner.path("userInfo").path("id").asLong()
        ).getId();

        String ownerAccess = owner.path("accessToken").asText();
        String memberAccess = member.path("accessToken").asText();
        String adminAccess = admin.path("accessToken").asText();

        // ADMIN can manage a lower role.
        mockMvc.perform(put("/api/v1/tenants/members/" + memberId + "/role")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminAccess)
                        .header(TENANT_HEADER, tenantId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("role", "KNOWLEDGE_MANAGER"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.role").value("KNOWLEDGE_MANAGER"));

        // OWNER can promote to ADMIN.
        mockMvc.perform(put("/api/v1/tenants/members/" + memberId + "/role")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAccess)
                        .header(TENANT_HEADER, tenantId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("role", "ADMIN"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.role").value("ADMIN"));

        mockMvc.perform(put("/api/v1/tenants/members/" + memberId + "/role")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminAccess)
                        .header(TENANT_HEADER, tenantId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("role", "MEMBER"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));

        mockMvc.perform(put("/api/v1/tenants/members/" + adminId + "/role")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + memberAccess)
                        .header(TENANT_HEADER, tenantId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("role", "MEMBER"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));

        mockMvc.perform(delete("/api/v1/tenants/members/" + ownerMemberId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminAccess)
                        .header(TENANT_HEADER, tenantId))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));

        // Owner can remove a non-owner admin.
        mockMvc.perform(delete("/api/v1/tenants/members/" + adminId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAccess)
                        .header(TENANT_HEADER, tenantId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));
    }

    @Test
    void memberCannotRemoveOrChangeRoles() throws Exception {
        JsonNode owner = register();
        JsonNode member = register();
        long tenantId = owner.path("workspaces").path(0).path("id").asLong();
        long memberId = addMember(tenantId, member.path("userInfo").path("id").asLong(), TenantRole.MEMBER);

        mockMvc.perform(put("/api/v1/tenants/members/" + memberId + "/role")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + member.path("accessToken").asText())
                        .header(TENANT_HEADER, tenantId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("role", "ADMIN"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));

        mockMvc.perform(delete("/api/v1/tenants/members/" + memberId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + member.path("accessToken").asText())
                        .header(TENANT_HEADER, tenantId))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));
    }

    @Test
    void selfChangesAndForeignMemberIdsAreRejected() throws Exception {
        JsonNode owner = register();
        JsonNode other = register();
        long tenantId = owner.path("workspaces").path(0).path("id").asLong();
        long ownerMemberId = memberMapper.selectByTenantAndUser(
                tenantId, owner.path("userInfo").path("id").asLong()
        ).getId();
        long otherTenantId = other.path("workspaces").path(0).path("id").asLong();
        long foreignMemberId = memberMapper.selectByTenantAndUser(
                otherTenantId, other.path("userInfo").path("id").asLong()
        ).getId();
        String ownerAccess = owner.path("accessToken").asText();

        mockMvc.perform(delete("/api/v1/tenants/members/" + ownerMemberId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAccess)
                        .header(TENANT_HEADER, tenantId))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(409));

        mockMvc.perform(put("/api/v1/tenants/members/" + foreignMemberId + "/role")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAccess)
                        .header(TENANT_HEADER, tenantId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("role", "MEMBER"))))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(404));
    }

    private long addMember(long tenantId, long userId, TenantRole role) {
        SysTenantMember member = new SysTenantMember();
        member.setTenantId(tenantId);
        member.setUserId(userId);
        member.setRole(role);
        member.setStatus(MemberStatus.ACTIVE);
        member.setJoinedAt(OffsetDateTime.now());
        memberMapper.insert(member);
        return member.getId();
    }

    private JsonNode register() throws Exception {
        String username = "mem_" + UUID.randomUUID().toString().substring(0, 8);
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
