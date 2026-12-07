package com.knowflow.member;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.knowflow.member.entity.SysTenantInvitation;
import com.knowflow.member.enums.InvitationStatus;
import com.knowflow.member.mapper.SysTenantInvitationMapper;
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
import org.springframework.jdbc.core.JdbcTemplate;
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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class InvitationIntegrationTest {

    private static final String TENANT_HEADER = "X-Tenant-Id";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private SysTenantInvitationMapper invitationMapper;

    @Autowired
    private SysTenantMemberMapper memberMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void createAndAcceptInvitationAddsMember() throws Exception {
        JsonNode owner = register();
        JsonNode invitee = register();
        long tenantId = owner.path("workspaces").path(0).path("id").asLong();
        String ownerAccess = owner.path("accessToken").asText();
        String inviteeAccess = invitee.path("accessToken").asText();
        String inviteeEmail = invitee.path("userInfo").path("email").asText();

        JsonNode invitation = invite(ownerAccess, tenantId, inviteeEmail, "MEMBER");
        String token = invitation.path("invitationToken").asText();
        assertThat(token).isNotBlank();

        mockMvc.perform(get("/api/v1/tenants/members/invitations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAccess)
                        .header(TENANT_HEADER, tenantId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].status").value("PENDING"))
                .andExpect(jsonPath("$.data[0].invitationToken").doesNotExist());

        mockMvc.perform(post("/api/v1/tenants/members/invitations/accept")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + inviteeAccess)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("token", token))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.role").value("MEMBER"));

        SysTenantInvitation stored = invitationMapper.selectByTokenHashForUpdate(
                new com.knowflow.auth.service.TokenHashService().sha256Hex(token)
        );
        assertThat(stored.getStatus()).isEqualTo(InvitationStatus.ACCEPTED);
        assertThat(stored.getAcceptedBy()).isEqualTo(invitee.path("userInfo").path("id").asLong());

        mockMvc.perform(post("/api/v1/tenants/members/invitations/accept")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + inviteeAccess)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("token", token))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(409));
    }

    @Test
    void duplicatePendingInvitationAndRoleScopeAreEnforced() throws Exception {
        JsonNode owner = register();
        JsonNode admin = register();
        long tenantId = owner.path("workspaces").path(0).path("id").asLong();
        String ownerAccess = owner.path("accessToken").asText();
        String adminAccess = admin.path("accessToken").asText();
        addMember(tenantId, admin.path("userInfo").path("id").asLong(), TenantRole.ADMIN);

        String targetEmail = uniqueEmail("dup");
        invite(ownerAccess, tenantId, targetEmail, "MEMBER");
        mockMvc.perform(post("/api/v1/tenants/members/invitations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAccess)
                        .header(TENANT_HEADER, tenantId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", targetEmail,
                                "role", "MEMBER"
                        ))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(409));

        mockMvc.perform(post("/api/v1/tenants/members/invitations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminAccess)
                        .header(TENANT_HEADER, tenantId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", uniqueEmail("admin-scope"),
                                "role", "ADMIN"
                        ))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));

        mockMvc.perform(post("/api/v1/tenants/members/invitations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAccess)
                        .header(TENANT_HEADER, tenantId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", uniqueEmail("owner-scope"),
                                "role", "ADMIN"
                        ))))
                .andExpect(status().isOk());
    }

    @Test
    void expiredInvitationIsRejectedAndMarkedExpired() throws Exception {
        JsonNode owner = register();
        JsonNode invitee = register();
        long tenantId = owner.path("workspaces").path(0).path("id").asLong();
        String ownerAccess = owner.path("accessToken").asText();
        String inviteeAccess = invitee.path("accessToken").asText();
        String inviteeEmail = invitee.path("userInfo").path("email").asText();

        JsonNode invitation = invite(ownerAccess, tenantId, inviteeEmail, "MEMBER");
        String token = invitation.path("invitationToken").asText();
        long invitationId = invitation.path("id").asLong();

        jdbcTemplate.update("""
                UPDATE sys_tenant_invitation
                SET expires_at = now() - interval '1 day'
                WHERE id = ?
                """, invitationId);

        mockMvc.perform(post("/api/v1/tenants/members/invitations/accept")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + inviteeAccess)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("token", token))))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value(422));

        SysTenantInvitation stored = invitationMapper.selectByIdAndTenant(invitationId, tenantId);
        assertThat(stored.getStatus()).isEqualTo(InvitationStatus.EXPIRED);
    }

    @Test
    void emailMismatchAndCancelAreHandled() throws Exception {
        JsonNode owner = register();
        JsonNode invitee = register();
        long tenantId = owner.path("workspaces").path(0).path("id").asLong();
        String ownerAccess = owner.path("accessToken").asText();
        String inviteeAccess = invitee.path("accessToken").asText();

        JsonNode mismatch = invite(ownerAccess, tenantId, uniqueEmail("other"), "MEMBER");
        mockMvc.perform(post("/api/v1/tenants/members/invitations/accept")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + inviteeAccess)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "token", mismatch.path("invitationToken").asText()
                        ))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));

        JsonNode cancelled = invite(ownerAccess, tenantId, uniqueEmail("cancel"), "MEMBER");
        long cancelledId = cancelled.path("id").asLong();
        mockMvc.perform(delete("/api/v1/tenants/members/invitations/" + cancelledId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAccess)
                        .header(TENANT_HEADER, tenantId))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/tenants/members/invitations/accept")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + inviteeAccess)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "token", cancelled.path("invitationToken").asText()
                        ))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(409));
    }

    @Test
    void invitationManagementRequiresTenantHeaderAndPermission() throws Exception {
        JsonNode owner = register();
        JsonNode member = register();
        long tenantId = owner.path("workspaces").path(0).path("id").asLong();
        String ownerAccess = owner.path("accessToken").asText();
        String memberAccess = member.path("accessToken").asText();
        addMember(tenantId, member.path("userInfo").path("id").asLong(), TenantRole.MEMBER);

        mockMvc.perform(post("/api/v1/tenants/members/invitations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAccess)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", uniqueEmail("no-header"),
                                "role", "MEMBER"
                        ))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));

        mockMvc.perform(get("/api/v1/tenants/members/invitations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + memberAccess)
                        .header(TENANT_HEADER, tenantId))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));
    }

    private JsonNode invite(
            String ownerAccess,
            long tenantId,
            String email,
            String role
    ) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/tenants/members/invitations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAccess)
                        .header(TENANT_HEADER, tenantId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", email,
                                "role", role
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).path("data");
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
        String username = "inv_" + UUID.randomUUID().toString().substring(0, 8);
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

    private String uniqueEmail(String prefix) {
        return prefix + "_" + UUID.randomUUID().toString().substring(0, 8) + "@example.com";
    }
}
