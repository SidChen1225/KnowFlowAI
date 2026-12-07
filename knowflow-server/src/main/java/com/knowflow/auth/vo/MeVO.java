package com.knowflow.auth.vo;

import com.knowflow.tenant.enums.TenantRole;

import java.util.List;

/**
 * Current-user response. The current workspace fields are populated by the tenant
 * context stage; before that they remain null/empty.
 */
public record MeVO(
        UserInfoVO userInfo,
        List<WorkspaceVO> workspaces,
        WorkspaceVO currentWorkspace,
        TenantRole currentRole,
        List<String> permissions
) {
}
