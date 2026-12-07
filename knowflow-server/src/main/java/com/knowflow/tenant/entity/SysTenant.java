package com.knowflow.tenant.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.knowflow.common.entity.BaseEntity;
import com.knowflow.tenant.enums.TenantPlan;
import com.knowflow.tenant.enums.TenantStatus;
import lombok.Getter;
import lombok.Setter;

/**
 * Enterprise workspace (tenant). slug is globally unique; owner_user_id points at
 * the user who created the workspace and is not by itself an authorization source.
 */
@Getter
@Setter
@TableName("sys_tenant")
public class SysTenant extends BaseEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String name;

    private String slug;

    private String industry;

    private String emailDomain;

    private TenantPlan plan;

    private TenantStatus status;

    private Long ownerUserId;
}
