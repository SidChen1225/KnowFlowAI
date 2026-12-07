package com.knowflow.common.security;

import com.knowflow.auth.entity.SysRefreshToken;
import com.knowflow.auth.mapper.SysRefreshTokenMapper;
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
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import securitytest.SecurityProbeController;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(SecurityProbeController.class)
@Transactional
class SecurityIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtProperties jwtProperties;

    @Autowired
    private JwtTokenProvider jwtTokenProvider;

    @Autowired
    private SysUserMapper userMapper;

    @Autowired
    private SysRefreshTokenMapper refreshTokenMapper;

    @Test
    void anonymousPublicEndpointIsAccessible() throws Exception {
        mockMvc.perform(get("/api/v1/system/info"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));
    }

    @Test
    void publicEndpointIgnoresInvalidBearerToken() throws Exception {
        mockMvc.perform(get("/api/v1/system/info")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer not-a-jwt"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));
    }

    @Test
    void protectedEndpointWithoutTokenReturnsUnified401() throws Exception {
        mockMvc.perform(get("/api/v1/test/protected"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.code").value(401));
    }

    @Test
    void invalidJwtReturnsUnified401() throws Exception {
        mockMvc.perform(get("/api/v1/test/protected")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer not-a-jwt"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.code").value(401));
    }

    @Test
    void expiredJwtReturnsUnified401() throws Exception {
        SysUser user = createUser(UserStatus.ACTIVE);
        UUID familyId = createActiveSession(user.getId());

        JwtTokenProvider pastProvider = new JwtTokenProvider(
                jwtProperties,
                Clock.fixed(Instant.now().minus(Duration.ofHours(2)), ZoneOffset.UTC)
        );
        String expiredToken = pastProvider.createAccessToken(user.getId(), familyId);

        mockMvc.perform(get("/api/v1/test/protected")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + expiredToken))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(401));
    }

    @Test
    void missingUserIsRejected() throws Exception {
        String token = jwtTokenProvider.createAccessToken(999_999L, UUID.randomUUID());

        mockMvc.perform(get("/api/v1/test/protected")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(401));
    }

    @Test
    void disabledUserIsRejected() throws Exception {
        SysUser user = createUser(UserStatus.DISABLED);
        UUID familyId = createActiveSession(user.getId());
        String token = jwtTokenProvider.createAccessToken(user.getId(), familyId);

        mockMvc.perform(get("/api/v1/test/protected")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(401));
    }

    @Test
    void userWithRevokedSessionIsRejected() throws Exception {
        SysUser user = createUser(UserStatus.ACTIVE);
        UUID familyId = UUID.randomUUID();
        String token = jwtTokenProvider.createAccessToken(user.getId(), familyId);

        mockMvc.perform(get("/api/v1/test/protected")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(401));
    }

    @Test
    void validJwtReachesProtectedEndpoint() throws Exception {
        SysUser user = createUser(UserStatus.ACTIVE);
        UUID familyId = createActiveSession(user.getId());
        String token = jwtTokenProvider.createAccessToken(user.getId(), familyId);

        mockMvc.perform(get("/api/v1/test/protected")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").value("ok"));
    }

    @Test
    void authenticatedUserWithoutRequiredAuthorityGetsUnified403() throws Exception {
        SysUser user = createUser(UserStatus.ACTIVE);
        UUID familyId = createActiveSession(user.getId());
        String token = jwtTokenProvider.createAccessToken(user.getId(), familyId);

        mockMvc.perform(get("/api/v1/test/admin")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.code").value(403));
    }

    @Test
    void corsPreflightIsAllowedWithoutAuthentication() throws Exception {
        mockMvc.perform(options("/api/v1/test/protected")
                        .header(HttpHeaders.ORIGIN, "http://localhost:5173")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET"))
                .andExpect(status().isOk())
                .andExpect(header().string(
                        HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN,
                        "http://localhost:5173"
                ));
    }

    private SysUser createUser(UserStatus status) {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        SysUser user = new SysUser();
        user.setUsername("u_" + suffix);
        user.setEmail("u_" + suffix + "@example.com");
        user.setPasswordHash("$2a$12$012345678901234567890u0123456789012345678901234567890");
        user.setDisplayName("Security Test");
        user.setStatus(status);
        userMapper.insert(user);
        return user;
    }

    private UUID createActiveSession(Long userId) {
        UUID familyId = UUID.randomUUID();
        SysRefreshToken token = new SysRefreshToken();
        token.setUserId(userId);
        token.setTenantId(null);
        token.setFamilyId(familyId);
        token.setTokenHash(UUID.randomUUID().toString().replace("-", "")
                + UUID.randomUUID().toString().replace("-", ""));
        token.setExpiresAt(OffsetDateTime.now().plusDays(1));
        refreshTokenMapper.insert(token);
        return familyId;
    }
}
