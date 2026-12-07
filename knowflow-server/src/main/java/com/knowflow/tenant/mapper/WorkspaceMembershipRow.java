package com.knowflow.tenant.mapper;

import com.knowflow.tenant.enums.MemberStatus;
import com.knowflow.tenant.enums.TenantPlan;
import com.knowflow.tenant.enums.TenantRole;
import com.knowflow.tenant.enums.TenantStatus;
import lombok.Getter;
import lombok.Setter;

/**
 * Read model for login/me workspace lists. Deliberately not an entity so a join
 * result can never be passed to an update mapper by accident.
 */
@Getter
@Setter
public class WorkspaceMembershipRow {

    private Long tenantId;
    private String tenantName;
    private String slug;
    private TenantPlan plan;
    private TenantRole role;
    private MemberStatus memberStatus;
    private TenantStatus tenantStatus;
}
