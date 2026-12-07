package com.knowflow.auth.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.knowflow.common.entity.BaseEntity;
import com.knowflow.common.mybatis.UuidTypeHandler;
import lombok.Getter;
import lombok.Setter;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Server-side refresh token. Only the SHA-256 hash is stored; the raw token exists
 * only in the login/refresh response.
 *
 * <p>A rotation chain shares one familyId. The family is the revocable session and
 * is also referenced by the Access Token "sid" claim.</p>
 */
@Getter
@Setter
@TableName("sys_refresh_token")
public class SysRefreshToken extends BaseEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;

    /**
     * Login workspace snapshot for audit only; never used for authorization.
     */
    private Long tenantId;

    private String tokenHash;

    @TableField(typeHandler = UuidTypeHandler.class)
    private UUID familyId;

    private OffsetDateTime expiresAt;

    private OffsetDateTime revokedAt;

    private OffsetDateTime usedAt;

    /**
     * ROTATED / LOGOUT / REUSE_DETECTED / EXPIRED / ADMIN_REVOKED
     */
    private String revokedReason;

    private Long replacedByTokenId;
}
