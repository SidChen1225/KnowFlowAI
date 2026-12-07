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
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class MemberRemovalTransactionTest {

    private static final String TENANT_HEADER = "X-Tenant-Id";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private SysTenantMemberMapper memberMapper;

    @MockitoSpyBean
    private SysTenantMemberMapper spyMemberMapper;

    @AfterEach
    void cleanup() {
        jdbcTemplate.update("""
                DELETE FROM sys_refresh_token
                WHERE user_id IN (SELECT id FROM sys_user WHERE username LIKE 'p741tx_%')
                """);
        jdbcTemplate.update("""
                DELETE FROM sys_tenant
                WHERE owner_user_id IN (SELECT id FROM sys_user WHERE username LIKE 'p741tx_%')
                """);
        jdbcTemplate.update("DELETE FROM sys_user WHERE username LIKE 'p741tx_%'");
    }

    @Test
    void keyRevocationRollsBackWhenMemberDeleteFails() throws Exception {
        JsonNode owner = register();
        JsonNode admin = register();
        long tenantId = owner.path("workspaces").path(0).path("id").asLong();
        long adminRow = addMember(
                tenantId, admin.path("userInfo").path("id").asLong(), TenantRole.ADMIN
        );
        Created key = createKey(admin.path("accessToken").asText(), tenantId);

        doThrow(new IllegalStateException("forced member delete failure"))
                .when(spyMemberMapper)
                .deleteByIdAndTenant(anyLong(), anyLong());

        mockMvc.perform(delete("/api/v1/tenants/members/" + adminRow)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer "
                                + owner.path("accessToken").asText())
                        .header(TENANT_HEADER, tenantId))
                .andExpect(status().is5xxServerError());

        Integer memberCount = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM sys_tenant_member WHERE id = ? AND tenant_id = ?",
                Integer.class, adminRow, tenantId
        );
        String revokedAt = jdbcTemplate.queryForObject(
                "SELECT revoked_at::text FROM tenant_api_key WHERE id = ?",
                String.class, key.id
        );
        assertThat(memberCount).isEqualTo(1);
        assertThat(revokedAt).isNull();
    }

    private Created createKey(String token, long tenantId) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/settings/api-keys")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header(TENANT_HEADER, tenantId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Rollback Key",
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
        String username = "p741tx_" + UUID.randomUUID().toString().substring(0, 8);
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
