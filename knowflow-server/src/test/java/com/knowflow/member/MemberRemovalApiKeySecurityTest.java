package com.knowflow.member;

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
import java.util.Map;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class MemberRemovalApiKeySecurityTest {

    private static final String TENANT_HEADER = "X-Tenant-Id";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private SysTenantMemberMapper memberMapper;

    @AfterEach
    void cleanup() {
        jdbcTemplate.update("""
                DELETE FROM sys_refresh_token
                WHERE user_id IN (SELECT id FROM sys_user WHERE username LIKE 'p741rm_%')
                """);
        jdbcTemplate.update("""
                DELETE FROM sys_tenant
                WHERE owner_user_id IN (SELECT id FROM sys_user WHERE username LIKE 'p741rm_%')
                """);
        jdbcTemplate.update("DELETE FROM sys_user WHERE username LIKE 'p741rm_%'");
    }

    @Test
    void removingMemberRevokesCurrentTenantKeyButKeepsOtherTenantKeyAndJwt() throws Exception {
        JsonNode ownerA = register();
        JsonNode adminB = register();
        long tenantA = ownerA.path("workspaces").path(0).path("id").asLong();
        long tenantB = adminB.path("workspaces").path(0).path("id").asLong();
        long adminRow = addMember(
                tenantA, adminB.path("userInfo").path("id").asLong(), TenantRole.ADMIN
        );
        String adminToken = adminB.path("accessToken").asText();

        Created keyA = createKey(adminToken, tenantA, "Tenant A Key");
        Created keyB = createKey(adminToken, tenantB, "Tenant B Key");

        mockMvc.perform(delete("/api/v1/tenants/members/" + adminRow)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer "
                                + ownerA.path("accessToken").asText())
                        .header(TENANT_HEADER, tenantA))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/knowledge-bases")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + keyA.secret))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/v1/knowledge-bases")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + keyB.secret))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/knowledge-bases")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .header(TENANT_HEADER, tenantA))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/v1/knowledge-bases")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .header(TENANT_HEADER, tenantB))
                .andExpect(status().isOk());

        // Refresh tokens are not globally revoked on member removal. The user keeps
        // other-tenant sessions, while the removed tenant is denied per request.
        MvcResult refreshed = mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "refreshToken", adminB.path("refreshToken").asText()
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        String refreshedToken = objectMapper.readTree(
                refreshed.getResponse().getContentAsString()
        ).path("data").path("accessToken").asText();
        mockMvc.perform(get("/api/v1/knowledge-bases")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + refreshedToken)
                        .header(TENANT_HEADER, tenantB))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/knowledge-bases")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + refreshedToken)
                        .header(TENANT_HEADER, tenantA))
                .andExpect(status().isForbidden());
    }

    @Test
    void filterRejectsActiveKeyWhenMembershipIsMissingOrDisabled() throws Exception {
        JsonNode owner = register();
        JsonNode adminMissing = register();
        JsonNode adminDisabled = register();
        long tenantId = owner.path("workspaces").path(0).path("id").asLong();
        long missingRow = addMember(
                tenantId, adminMissing.path("userInfo").path("id").asLong(), TenantRole.ADMIN
        );
        long disabledRow = addMember(
                tenantId, adminDisabled.path("userInfo").path("id").asLong(), TenantRole.ADMIN
        );
        Created missingKey = createKey(
                adminMissing.path("accessToken").asText(), tenantId, "Missing Membership"
        );
        Created disabledKey = createKey(
                adminDisabled.path("accessToken").asText(), tenantId, "Disabled Membership"
        );

        // Bypass MemberService: simulate a removal that forgot to revoke keys.
        memberMapper.deleteByIdAndTenant(missingRow, tenantId);
        // Bypass MemberService: simulate a status change that forgot to revoke keys.
        memberMapper.updateStatus(disabledRow, tenantId, MemberStatus.DISABLED);

        mockMvc.perform(get("/api/v1/knowledge-bases")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + missingKey.secret))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/v1/knowledge-bases")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + disabledKey.secret))
                .andExpect(status().isUnauthorized());
    }

    private Created createKey(String token, long tenantId, String name) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/settings/api-keys")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header(TENANT_HEADER, tenantId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", name,
                                "scopes", java.util.List.of("chat:use", "knowledge:read")
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode data = objectMapper.readTree(result.getResponse().getContentAsString())
                .path("data");
        return new Created(data.path("id").asLong(), data.path("secret").asText());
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
        String username = "p741rm_" + UUID.randomUUID().toString().substring(0, 8);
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

    private record Created(long id, String secret) {
    }
}
