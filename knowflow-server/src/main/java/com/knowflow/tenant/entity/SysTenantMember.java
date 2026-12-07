package com.knowflow.tenant.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.knowflow.common.entity.BaseEntity;
import com.knowflow.tenant.enums.MemberStatus;
import com.knowflow.tenant.enums.TenantRole;
import lombok.Getter;
import lombok.Setter;

import java.time.OffsetDateTime;

/**
 * Membership join between a global user and a tenant. The composite unique key
 * (tenant_id, user_id) prevents duplicate membership.
 */
@Getter
@Setter
@TableName("sys_tenant_member")
public class SysTenantMember extends BaseEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long tenantId;

    private Long userId;

    private TenantRole role;

    private MemberStatus status;

    private Long invitedBy;

    private OffsetDateTime joinedAt;

    private Long departmentId;
}
