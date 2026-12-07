package com.knowflow.auth.service;

import com.knowflow.auth.entity.SysRefreshToken;
import com.knowflow.auth.mapper.SysRefreshTokenMapper;
import com.knowflow.common.exception.BusinessException;
import com.knowflow.common.exception.ErrorCode;
import com.knowflow.common.security.JwtProperties;
import com.knowflow.user.entity.SysUser;
import com.knowflow.user.enums.UserStatus;
import com.knowflow.user.mapper.SysUserMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Owns login sessions and refresh-token rotation.
 *
 * <p>Rotation locks the stable oldest row of a family, so all refresh attempts for
 * one login serialize. A reused old token revokes the whole family. The family
 * revocation is intentionally committed even though the request returns 401;
 * otherwise the security response would be rolled back.</p>
 */
@Service
@RequiredArgsConstructor
public class RefreshTokenService {

    private final SysRefreshTokenMapper refreshTokenMapper;
    private final SysUserMapper userMapper;
    private final TokenHashService tokenHashService;
    private final JwtProperties jwtProperties;
    private final Clock clock;

    public IssuedSession issueSession(Long userId) {
        UUID familyId = UUID.randomUUID();
        String rawToken = tokenHashService.generateOpaqueToken();
        OffsetDateTime expiresAt = OffsetDateTime.now(clock)
                .plus(jwtProperties.getRefreshTokenTtl());

        SysRefreshToken token = new SysRefreshToken();
        token.setUserId(userId);
        token.setTenantId(null);
        token.setTokenHash(tokenHashService.sha256Hex(rawToken));
        token.setFamilyId(familyId);
        token.setExpiresAt(expiresAt);
        refreshTokenMapper.insert(token);

        return new IssuedSession(rawToken, familyId, expiresAt);
    }

    @Transactional(noRollbackFor = RefreshTokenException.class)
    public RotatedSession rotate(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            throw new RefreshTokenException("刷新令牌不能为空");
        }

        String tokenHash = tokenHashService.sha256Hex(rawToken);
        SysRefreshToken observed = refreshTokenMapper.selectByTokenHash(tokenHash);
        if (observed == null || observed.getFamilyId() == null) {
            throw new RefreshTokenException("刷新令牌无效，请重新登录");
        }

        UUID familyId = observed.getFamilyId();
        // The oldest family row is the mutex. It remains present after rotation.
        Long familyRoot = refreshTokenMapper.lockFamilyRoot(familyId);
        if (familyRoot == null) {
            throw new RefreshTokenException("刷新令牌无效，请重新登录");
        }

        SysRefreshToken current = refreshTokenMapper.selectByTokenHashForUpdate(tokenHash);
        if (current == null) {
            throw new RefreshTokenException("刷新令牌无效，请重新登录");
        }

        // A token that was already rotated or marked used is a replay.
        if (current.getUsedAt() != null || "ROTATED".equals(current.getRevokedReason())) {
            refreshTokenMapper.revokeFamily(familyId, "REUSE_DETECTED");
            throw new RefreshTokenException("刷新令牌已失效，请重新登录");
        }

        if (current.getRevokedAt() != null) {
            throw new RefreshTokenException("刷新令牌已失效，请重新登录");
        }

        OffsetDateTime now = OffsetDateTime.now(clock);
        if (!current.getExpiresAt().isAfter(now)) {
            refreshTokenMapper.markExpired(current.getId(), now);
            throw new RefreshTokenException("刷新令牌已过期，请重新登录");
        }

        SysUser user = userMapper.selectById(current.getUserId());
        if (user == null || user.getStatus() != UserStatus.ACTIVE) {
            refreshTokenMapper.revokeFamily(familyId, "ADMIN_REVOKED");
            throw new RefreshTokenException("用户状态无效，请重新登录");
        }

        String newRawToken = tokenHashService.generateOpaqueToken();
        OffsetDateTime newExpiresAt = now.plus(jwtProperties.getRefreshTokenTtl());

        SysRefreshToken next = new SysRefreshToken();
        next.setUserId(current.getUserId());
        next.setTenantId(null);
        next.setTokenHash(tokenHashService.sha256Hex(newRawToken));
        next.setFamilyId(familyId);
        next.setExpiresAt(newExpiresAt);
        refreshTokenMapper.insert(next);

        int updated = refreshTokenMapper.markRotated(
                current.getId(), now, now, next.getId()
        );
        if (updated != 1) {
            refreshTokenMapper.revokeFamily(familyId, "REUSE_DETECTED");
            throw new RefreshTokenException("刷新令牌已失效，请重新登录");
        }

        return new RotatedSession(user.getId(), newRawToken, familyId, newExpiresAt);
    }

    public void revokeForUser(Long userId, UUID familyId, String reason) {
        if (userId == null || familyId == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "登录状态无效");
        }
        refreshTokenMapper.revokeFamilyForUser(familyId, userId, reason);
    }

    public record IssuedSession(String rawToken, UUID familyId, OffsetDateTime expiresAt) {
    }

    public record RotatedSession(
            Long userId,
            String rawToken,
            UUID familyId,
            OffsetDateTime expiresAt
    ) {
    }

    public static class RefreshTokenException extends BusinessException {
        public RefreshTokenException(String message) {
            super(ErrorCode.UNAUTHORIZED, message);
        }
    }
}
