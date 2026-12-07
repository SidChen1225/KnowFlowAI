package com.knowflow.member.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.knowflow.common.entity.BaseEntity;
import com.knowflow.member.enums.InvitationStatus;
import com.knowflow.tenant.enums.TenantRole;
import lombok.Getter;
import lombok.Setter;

import java.time.OffsetDateTime;

/**
 * One-time invitation. token_hash is a SHA-256 digest; the raw token is not stored.
 * The DB check constraint excludes OWNER as an invitation role.
 */
@Getter
@Setter
@TableName("sys_tenant_invitation")
public class SysTenantInvitation extends BaseEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long tenantId;

    private String email;

    private TenantRole role;

    private String tokenHash;

    private Long invitedBy;

    private InvitationStatus status;

    private OffsetDateTime expiresAt;

    private OffsetDateTime acceptedAt;

    private Long acceptedBy;
}
