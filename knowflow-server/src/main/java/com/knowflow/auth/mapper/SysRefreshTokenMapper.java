package com.knowflow.auth.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.knowflow.auth.entity.SysRefreshToken;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.OffsetDateTime;
import java.util.UUID;

@Mapper
public interface SysRefreshTokenMapper extends BaseMapper<SysRefreshToken> {

    @Select("""
            SELECT *
            FROM sys_refresh_token
            WHERE token_hash = #{tokenHash}
            LIMIT 1
            """)
    SysRefreshToken selectByTokenHash(@Param("tokenHash") String tokenHash);

    @Select("""
            SELECT *
            FROM sys_refresh_token
            WHERE token_hash = #{tokenHash}
            FOR UPDATE
            """)
    SysRefreshToken selectByTokenHashForUpdate(@Param("tokenHash") String tokenHash);

    /**
     * A stable row inside a family acts as a family-level mutex. The oldest row is
     * never deleted during normal rotation, so all refresh requests for the same
     * family serialize here before touching the current token.
     */
    @Select("""
            SELECT id
            FROM sys_refresh_token
            WHERE family_id = #{familyId}
            ORDER BY id
            LIMIT 1
            FOR UPDATE
            """)
    Long lockFamilyRoot(@Param("familyId") UUID familyId);

    @Select("""
            SELECT EXISTS (
                SELECT 1
                FROM sys_refresh_token
                WHERE family_id = #{familyId}
                  AND user_id = #{userId}
                  AND revoked_at IS NULL
                  AND expires_at > now()
            )
            """)
    boolean existsActiveFamily(
            @Param("userId") Long userId,
            @Param("familyId") UUID familyId
    );

    /**
     * Revokes all still-active tokens in a family. Already-rotated rows keep their
     * ROTATED reason for audit.
     */
    @Update("""
            UPDATE sys_refresh_token
            SET revoked_at = COALESCE(revoked_at, now()),
                revoked_reason = #{reason},
                updated_at = now()
            WHERE family_id = #{familyId}
              AND revoked_at IS NULL
            """)
    int revokeFamily(
            @Param("familyId") UUID familyId,
            @Param("reason") String reason
    );

    @Update("""
            UPDATE sys_refresh_token
            SET revoked_at = COALESCE(revoked_at, now()),
                revoked_reason = #{reason},
                updated_at = now()
            WHERE family_id = #{familyId}
              AND user_id = #{userId}
              AND revoked_at IS NULL
            """)
    int revokeFamilyForUser(
            @Param("familyId") UUID familyId,
            @Param("userId") Long userId,
            @Param("reason") String reason
    );

    /**
     * Used when a member is disabled. Refresh tokens are user-level in the current
     * schema, so this revokes all user sessions; the JWT filter then rejects old
     * access tokens because their family is no longer active.
     */
    @Update("""
            UPDATE sys_refresh_token
            SET revoked_at = COALESCE(revoked_at, now()),
                revoked_reason = #{reason},
                updated_at = now()
            WHERE user_id = #{userId}
              AND revoked_at IS NULL
            """)
    int revokeAllForUser(
            @Param("userId") Long userId,
            @Param("reason") String reason
    );

    @Update("""
            UPDATE sys_refresh_token
            SET used_at = #{usedAt},
                revoked_at = #{revokedAt},
                revoked_reason = 'ROTATED',
                replaced_by_token_id = #{replacedByTokenId},
                updated_at = now()
            WHERE id = #{id}
              AND used_at IS NULL
              AND revoked_at IS NULL
            """)
    int markRotated(
            @Param("id") Long id,
            @Param("usedAt") OffsetDateTime usedAt,
            @Param("revokedAt") OffsetDateTime revokedAt,
            @Param("replacedByTokenId") Long replacedByTokenId
    );

    @Update("""
            UPDATE sys_refresh_token
            SET revoked_at = #{revokedAt},
                revoked_reason = 'EXPIRED',
                updated_at = now()
            WHERE id = #{id}
              AND revoked_at IS NULL
            """)
    int markExpired(
            @Param("id") Long id,
            @Param("revokedAt") OffsetDateTime revokedAt
    );
}
