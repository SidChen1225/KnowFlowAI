package com.knowflow.tenant.mapper;

import com.knowflow.tenant.enums.MemberStatus;
import com.knowflow.tenant.enums.TenantRole;
import lombok.Getter;
import lombok.Setter;

import java.time.OffsetDateTime;

/**
 * Read model for the member list. Joins sys_user without exposing password fields.
 */
@Getter
@Setter
public class MemberRow {

    private Long id;
    private Long userId;
    private String username;
    private String email;
    private String displayName;
    private TenantRole role;
    private MemberStatus status;
    private Long departmentId;
    private OffsetDateTime joinedAt;
}
