package com.knowflow.auth;

import com.knowflow.auth.service.AuthService;
import com.knowflow.auth.service.RefreshTokenService;
import com.knowflow.auth.service.TokenHashService;
import com.knowflow.auth.vo.AuthResultVO;
import com.knowflow.user.entity.SysUser;
import com.knowflow.user.mapper.SysUserMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Two concurrent rotations of the same token. The family root row lock must allow
 * exactly one winner; the loser is treated as replay and revokes the family.
 *
 * <p>This test is deliberately not @Transactional: both workers need independent
 * committed transactions, otherwise the row lock would be held by the test thread.
 */
@SpringBootTest
@ActiveProfiles("test")
class RefreshTokenConcurrencyIntegrationTest {

    @Autowired
    private AuthService authService;

    @Autowired
    private RefreshTokenService refreshTokenService;

    @Autowired
    private TokenHashService tokenHashService;

    @Autowired
    private SysUserMapper userMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private String username;

    @AfterEach
    void cleanup() {
        if (username == null) {
            return;
        }
        Long userId = jdbcTemplate.query(
                "SELECT id FROM sys_user WHERE username = ?",
                rs -> rs.next() ? rs.getLong(1) : null,
                username
        );
        if (userId != null) {
            jdbcTemplate.update("DELETE FROM sys_refresh_token WHERE user_id = ?", userId);
            jdbcTemplate.update("DELETE FROM sys_tenant_member WHERE user_id = ?", userId);
            jdbcTemplate.update("DELETE FROM sys_tenant WHERE owner_user_id = ?", userId);
            jdbcTemplate.update("DELETE FROM sys_user WHERE id = ?", userId);
        }
    }

    @Test
    void concurrentRotationHasOneWinnerAndRevokesFamilyOnReplay() throws Exception {
        username = "con_" + UUID.randomUUID().toString().substring(0, 8);
        AuthResultVO initial = authService.register(new com.knowflow.auth.dto.RegisterRequest(
                username,
                username + "@example.com",
                "Test123456"
        ));
        String rawToken = initial.refreshToken();
        String hash = tokenHashService.sha256Hex(rawToken);
        UUID familyId = refreshTokenServiceFamily(hash);

        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Callable<Object> rotation = () -> {
                start.await();
                try {
                    return refreshTokenService.rotate(rawToken);
                } catch (RuntimeException ex) {
                    return ex;
                }
            };
            Future<Object> first = pool.submit(rotation);
            Future<Object> second = pool.submit(rotation);
            start.countDown();

            List<Object> results = List.of(
                    first.get(15, TimeUnit.SECONDS),
                    second.get(15, TimeUnit.SECONDS)
            );

            assertThat(results).anyMatch(RefreshTokenService.RotatedSession.class::isInstance);
            assertThat(results).anyMatch(RefreshTokenService.RefreshTokenException.class::isInstance);

            Integer active = jdbcTemplate.queryForObject("""
                    SELECT count(*)
                    FROM sys_refresh_token
                    WHERE family_id = ?::uuid
                      AND revoked_at IS NULL
                    """, Integer.class, familyId.toString());
            assertThat(active).isZero();

            SysUser user = userMapper.findByAccount(username);
            assertThat(user).isNotNull();
        } finally {
            pool.shutdownNow();
        }
    }

    private UUID refreshTokenServiceFamily(String hash) {
        return jdbcTemplate.queryForObject(
                "SELECT family_id FROM sys_refresh_token WHERE token_hash = ?",
                UUID.class,
                hash
        );
    }
}
