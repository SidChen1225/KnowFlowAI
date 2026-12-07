package com.knowflow.user.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.knowflow.common.entity.BaseEntity;
import com.knowflow.user.enums.UserStatus;
import lombok.Getter;
import lombok.Setter;

import java.time.OffsetDateTime;

/**
 * Global user account. A user is not owned by a single tenant; tenant access is
 * represented by {@code sys_tenant_member}.
 */
@Getter
@Setter
@TableName("sys_user")
public class SysUser extends BaseEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    /**
     * Login name normalized to lower-case by the application.
     */
    private String username;

    /**
     * Login email normalized to lower-case by the application.
     */
    private String email;

    private String passwordHash;

    private String displayName;

    private String avatarUrl;

    private UserStatus status;

    private OffsetDateTime lastLoginAt;
}
