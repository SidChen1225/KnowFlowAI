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

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class MemberStatusIntegrationTest {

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
                WHERE user_id IN (SELECT id FROM sys_user WHERE username LIKE 'p7member_%')
                """);
        jdbcTemplate.update("""
                DELETE FROM sys_tenant
                WHERE owner_user_id IN (SELECT id FROM sys_user WHERE username LIKE 'p7member_%')
                """);
        jdbcTemplate.update("DELETE FROM sys_user WHERE username LIKE 'p7member_%'");
    }

    @Test
    void ownerDisablesMemberAndRevokesExistingTokens() throws Exception {
        JsonNode owner = register();
        JsonNode member = register();
        long tenantId = owner.path("workspaces").path(0).path("id").asLong();
        long memberRowId = addMember(
                tenantId, member.path("userInfo").path("id").asLong(), TenantRole.MEMBER
        );

        mockMvc.perform(put("/api/v1/tenants/members/" + memberRowId + "/status")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer "
                                + owner.path("accessToken").asText())
                        .header(TENANT_HEADER, tenantId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "status", "DISABLED"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("DISABLED"));

        mockMvc.perform(get("/api/v1/auth/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer "
                                + member.path("accessToken").asText())
                        .header(TENANT_HEADER, tenantId))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "refreshToken", member.path("refreshToken").asText()
                        ))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(401));

        MvcResult relogin = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "account", member.path("userInfo").path("email").asText(),
                                "password", "Test123456"
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        String newToken = objectMapper.readTree(relogin.getResponse().getContentAsString())
                .path("data").path("accessToken").asText();
        mockMvc.perform(get("/api/v1/auth/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + newToken)
                        .header(TENANT_HEADER, tenantId))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));
    }

    @Test
    void memberCannotChangeStatusAndCrossTenantIsNotFound() throws Exception {
        JsonNode ownerA = register();
        JsonNode ownerB = register();
        JsonNode member = register();
        long tenantA = ownerA.path("workspaces").path(0).path("id").asLong();
        long tenantB = ownerB.path("workspaces").path(0).path("id").asLong();
        long memberRow = addMember(
                tenantA, member.path("userInfo").path("id").asLong(), TenantRole.MEMBER
        );

        mockMvc.perform(put("/api/v1/tenants/members/" + memberRow + "/status")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer "
                                + member.path("accessToken").asText())
                        .header(TENANT_HEADER, tenantA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "status", "DISABLED"
                        ))))
                .andExpect(status().isForbidden());

        mockMvc.perform(put("/api/v1/tenants/members/" + memberRow + "/status")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer "
                                + ownerB.path("accessToken").asText())
                        .header(TENANT_HEADER, tenantB)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "status", "DISABLED"
                        ))))
                .andExpect(status().isNotFound());
    }

    @Test
    void disablingMemberRevokesTenantKeysButNotOtherTenantKeys() throws Exception {
        JsonNode owner = register();
        JsonNode admin = register();
        long tenantA = owner.path("workspaces").path(0).path("id").asLong();
        long tenantB = admin.path("workspaces").path(0).path("id").asLong();
        long adminRow = addMember(
                tenantA, admin.path("userInfo").path("id").asLong(), TenantRole.ADMIN
        );

        Created keyA = createKey(
                admin.path("accessToken").asText(), tenantA, "Tenant A Key"
        );
        Created keyB = createKey(
                admin.path("accessToken").asText(), tenantB, "Tenant B Key"
        );

        mockMvc.perform(put("/api/v1/tenants/members/" + adminRow + "/status")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer "
                                + owner.path("accessToken").asText())
                        .header(TENANT_HEADER, tenantA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "status", "DISABLED"
                        ))))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/knowledge-bases")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + keyA.secret))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/v1/knowledge-bases")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + keyB.secret))
                .andExpect(status().isOk());
    }

    @Test
    void cannotDisableSelfOrLastOwner() throws Exception {
        JsonNode owner = register();
        long tenantId = owner.path("workspaces").path(0).path("id").asLong();
        long ownerRow = jdbcTemplate.queryForObject("""
                SELECT id FROM sys_tenant_member
                WHERE tenant_id = ? AND user_id = ?
                """, Long.class, tenantId, owner.path("userInfo").path("id").asLong());

        mockMvc.perform(put("/api/v1/tenants/members/" + ownerRow + "/status")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer "
                                + owner.path("accessToken").asText())
                        .header(TENANT_HEADER, tenantId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "status", "DISABLED"
                        ))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(409));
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

    private record Created(long id, String secret) {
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
        String username = "p7member_" + UUID.randomUUID().toString().substring(0, 8);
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
