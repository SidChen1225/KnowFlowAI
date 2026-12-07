package com.knowflow.auth;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.knowflow.auth.entity.SysRefreshToken;
import com.knowflow.auth.mapper.SysRefreshTokenMapper;
import com.knowflow.auth.service.TokenHashService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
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
class RefreshTokenIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private SysRefreshTokenMapper refreshTokenMapper;

    @Autowired
    private TokenHashService tokenHashService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void refreshRotatesTokenAndKeepsFamilyActive() throws Exception {
        JsonNode auth = register();
        String access1 = auth.path("accessToken").asText();
        String refresh1 = auth.path("refreshToken").asText();

        MvcResult refreshed = mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "refreshToken", refresh1
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.data.refreshToken").isNotEmpty())
                .andReturn();

        JsonNode pair = objectMapper.readTree(refreshed.getResponse().getContentAsString()).path("data");
        String access2 = pair.path("accessToken").asText();
        String refresh2 = pair.path("refreshToken").asText();
        assertThat(access2).isNotEqualTo(access1);
        assertThat(refresh2).isNotEqualTo(refresh1);

        SysRefreshToken oldToken = refreshTokenMapper.selectByTokenHash(
                tokenHashService.sha256Hex(refresh1)
        );
        SysRefreshToken newToken = refreshTokenMapper.selectByTokenHash(
                tokenHashService.sha256Hex(refresh2)
        );
        assertThat(oldToken.getUsedAt()).isNotNull();
        assertThat(oldToken.getRevokedAt()).isNotNull();
        assertThat(oldToken.getRevokedReason()).isEqualTo("ROTATED");
        assertThat(oldToken.getReplacedByTokenId()).isEqualTo(newToken.getId());
        assertThat(newToken.getRevokedAt()).isNull();
        assertThat(newToken.getFamilyId()).isEqualTo(oldToken.getFamilyId());

        mockMvc.perform(get("/api/v1/test/protected")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + access2))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").value("ok"));
    }

    @Test
    void replayOfOldRefreshTokenRevokesWholeFamily() throws Exception {
        JsonNode auth = register();
        String access1 = auth.path("accessToken").asText();
        String refresh1 = auth.path("refreshToken").asText();

        MvcResult firstRefresh = mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "refreshToken", refresh1
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        String access2 = objectMapper.readTree(firstRefresh.getResponse().getContentAsString())
                .path("data").path("accessToken").asText();
        String refresh2 = objectMapper.readTree(firstRefresh.getResponse().getContentAsString())
                .path("data").path("refreshToken").asText();

        mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "refreshToken", refresh1
                        ))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(401));

        mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "refreshToken", refresh2
                        ))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(401));

        mockMvc.perform(get("/api/v1/test/protected")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + access2))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(401));

        String familyId = refreshTokenMapper.selectByTokenHash(
                tokenHashService.sha256Hex(refresh1)
        ).getFamilyId().toString();
        Integer active = jdbcTemplate.queryForObject("""
                SELECT count(*)
                FROM sys_refresh_token
                WHERE family_id = ?::uuid
                  AND revoked_at IS NULL
                """, Integer.class, familyId);
        assertThat(active).isZero();
        assertThat(access1).isNotBlank();
    }

    @Test
    void logoutRevokesSessionAndRefreshToken() throws Exception {
        JsonNode auth = register();
        String access = auth.path("accessToken").asText();
        String refresh = auth.path("refreshToken").asText();

        mockMvc.perform(post("/api/v1/auth/logout")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + access))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        mockMvc.perform(get("/api/v1/test/protected")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + access))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(401));

        mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "refreshToken", refresh
                        ))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(401));

        SysRefreshToken stored = refreshTokenMapper.selectByTokenHash(
                tokenHashService.sha256Hex(refresh)
        );
        assertThat(stored.getRevokedReason()).isEqualTo("LOGOUT");
    }

    @Test
    void meReturnsUserAndWorkspaces() throws Exception {
        JsonNode auth = register();
        String access = auth.path("accessToken").asText();

        mockMvc.perform(get("/api/v1/auth/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + access))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.userInfo.id").isNumber())
                .andExpect(jsonPath("$.data.userInfo.status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.workspaces[0].role").value("OWNER"))
                .andExpect(jsonPath("$.data.workspaces[0].permissions").isArray());
    }

    @Test
    void meWithoutAccessTokenIsUnauthorized() throws Exception {
        mockMvc.perform(get("/api/v1/auth/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(401));
    }

    @Test
    void invalidAndMissingRefreshTokenAreRejected() throws Exception {
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "refreshToken", "not-a-valid-token"
                        ))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(401));

        mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));
    }

    @Test
    void expiredRefreshTokenIsRejectedAndMarkedExpired() throws Exception {
        JsonNode auth = register();
        String refresh = auth.path("refreshToken").asText();
        String hash = tokenHashService.sha256Hex(refresh);

        jdbcTemplate.update("""
                UPDATE sys_refresh_token
                SET expires_at = now() - interval '1 day'
                WHERE token_hash = ?
                """, hash);

        mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "refreshToken", refresh
                        ))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(401));

        SysRefreshToken stored = refreshTokenMapper.selectByTokenHash(hash);
        assertThat(stored.getRevokedReason()).isEqualTo("EXPIRED");
    }

    private JsonNode register() throws Exception {
        String username = "ref_" + UUID.randomUUID().toString().substring(0, 8);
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
