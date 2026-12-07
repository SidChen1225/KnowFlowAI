package com.knowflow.auth;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.knowflow.auth.entity.SysRefreshToken;
import com.knowflow.auth.mapper.SysRefreshTokenMapper;
import com.knowflow.auth.service.TokenHashService;
import com.knowflow.tenant.entity.SysTenantMember;
import com.knowflow.tenant.enums.MemberStatus;
import com.knowflow.tenant.enums.TenantRole;
import com.knowflow.tenant.mapper.SysTenantMapper;
import com.knowflow.tenant.mapper.SysTenantMemberMapper;
import com.knowflow.user.entity.SysUser;
import com.knowflow.user.enums.UserStatus;
import com.knowflow.user.mapper.SysUserMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;
import securitytest.SecurityProbeController;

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
@Import(SecurityProbeController.class)
@Transactional
class AuthIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private SysUserMapper userMapper;

    @Autowired
    private SysTenantMemberMapper memberMapper;

    @Autowired
    private SysTenantMapper tenantMapper;

    @Autowired
    private SysRefreshTokenMapper refreshTokenMapper;

    @Autowired
    private TokenHashService tokenHashService;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Test
    void registerCreatesUserWorkspaceOwnerAndUsableSession() throws Exception {
        String username = uniqueUsername();
        String email = username + "@example.com";
        String password = "Test123456";

        MvcResult result = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "username", username,
                                "email", email,
                                "password", password
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.data.userInfo.username").value(username))
                .andExpect(jsonPath("$.data.userInfo.email").value(email))
                .andExpect(jsonPath("$.data.workspaces[0].role").value("OWNER"))
                .andExpect(jsonPath("$.data.workspaces[0].permissions").isArray())
                .andReturn();

        JsonNode data = objectMapper.readTree(result.getResponse().getContentAsString()).path("data");
        String accessToken = data.path("accessToken").asText();
        String refreshToken = data.path("refreshToken").asText();
        assertThat(accessToken).isNotBlank();
        assertThat(refreshToken).isNotBlank();
        assertThat(data.path("expiresIn").asLong()).isEqualTo(1800L);

        SysUser user = userMapper.findByAccount(email);
        assertThat(user).isNotNull();
        assertThat(user.getPasswordHash()).isNotEqualTo(password);
        assertThat(user.getPasswordHash()).startsWith("$2");
        assertThat(user.getStatus()).isEqualTo(UserStatus.ACTIVE);

        long tenantId = data.path("workspaces").path(0).path("id").asLong();
        SysTenantMember member = memberMapper.selectByTenantAndUser(tenantId, user.getId());
        assertThat(member).isNotNull();
        assertThat(member.getRole()).isEqualTo(TenantRole.OWNER);
        assertThat(member.getStatus()).isEqualTo(MemberStatus.ACTIVE);

        SysRefreshToken stored = refreshTokenMapper.selectByTokenHash(
                tokenHashService.sha256Hex(refreshToken)
        );
        assertThat(stored).isNotNull();
        assertThat(stored.getTokenHash()).isNotEqualTo(refreshToken);
        assertThat(stored.getFamilyId()).isNotNull();
        assertThat(stored.getExpiresAt()).isNotNull();

        mockMvc.perform(get("/api/v1/test/protected")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").value("ok"));
    }

    @Test
    void duplicateEmailAndUsernameReturnConflict() throws Exception {
        String username = uniqueUsername();
        String email = username + "@example.com";

        register(username, email).andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "username", uniqueUsername(),
                                "email", email,
                                "password", "Test123456"
                        ))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(409));

        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "username", username,
                                "email", uniqueUsername() + "@example.com",
                                "password", "Test123456"
                        ))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(409));

        assertThat(userMapper.selectCount(null)).isEqualTo(1L);
        assertThat(tenantMapper.selectCount(null)).isEqualTo(1L);
        assertThat(memberMapper.selectCount(null)).isEqualTo(1L);
    }

    @Test
    void loginByEmailAndUsernameWorks() throws Exception {
        String username = uniqueUsername();
        String email = username + "@example.com";
        String password = "Test123456";
        register(username, email).andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "account", email,
                                "password", password
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.data.refreshToken").isNotEmpty())
                .andExpect(jsonPath("$.data.workspaces[0].role").value("OWNER"));

        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "account", username.toUpperCase(),
                                "password", password
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.userInfo.username").value(username))
                .andExpect(jsonPath("$.data.accessToken").isNotEmpty());
    }

    @Test
    void wrongPasswordReturnsGenericUnauthorized() throws Exception {
        String username = uniqueUsername();
        register(username, username + "@example.com").andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "account", username,
                                "password", "WrongPass123"
                        ))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(401))
                .andExpect(jsonPath("$.message").value("账号或密码错误"));
    }

    @Test
    void disabledUserCannotLogin() throws Exception {
        String username = uniqueUsername();
        SysUser user = new SysUser();
        user.setUsername(username);
        user.setEmail(username + "@example.com");
        user.setPasswordHash(passwordEncoder.encode("Test123456"));
        user.setDisplayName(username);
        user.setStatus(UserStatus.DISABLED);
        userMapper.insert(user);

        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "account", username,
                                "password", "Test123456"
                        ))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(401));
    }

    private org.springframework.test.web.servlet.ResultActions register(String username, String email)
            throws Exception {
        return mockMvc.perform(post("/api/v1/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                        "username", username,
                        "email", email,
                        "password", "Test123456"
                ))));
    }

    private String uniqueUsername() {
        return "reg_" + UUID.randomUUID().toString().substring(0, 8);
    }
}
