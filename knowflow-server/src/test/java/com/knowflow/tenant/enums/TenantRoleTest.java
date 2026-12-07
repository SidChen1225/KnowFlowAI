package com.knowflow.tenant.enums;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TenantRoleTest {

    @Test
    void ownerCanInviteAdminButAdminCannotInvitePeer() {
        assertThat(TenantRole.OWNER.canInvite(TenantRole.ADMIN)).isTrue();
        assertThat(TenantRole.OWNER.canInvite(TenantRole.OWNER)).isFalse();
        assertThat(TenantRole.ADMIN.canInvite(TenantRole.ADMIN)).isFalse();
        assertThat(TenantRole.ADMIN.canInvite(TenantRole.KNOWLEDGE_MANAGER)).isTrue();
        assertThat(TenantRole.ADMIN.canInvite(TenantRole.MEMBER)).isTrue();
    }

    @Test
    void adminCannotManageOwnerOrPeer() {
        assertThat(TenantRole.OWNER.canManage(TenantRole.OWNER)).isTrue();
        assertThat(TenantRole.ADMIN.canManage(TenantRole.OWNER)).isFalse();
        assertThat(TenantRole.ADMIN.canManage(TenantRole.ADMIN)).isFalse();
        assertThat(TenantRole.ADMIN.canManage(TenantRole.MEMBER)).isTrue();
    }

    @Test
    void permissionsAreCentralizedByRole() {
        assertThat(TenantRole.OWNER.hasPermission(TenantPermission.SETTINGS_MANAGE)).isTrue();
        assertThat(TenantRole.ADMIN.hasPermission(TenantPermission.SETTINGS_MANAGE)).isFalse();
        assertThat(TenantRole.MEMBER.hasPermission(TenantPermission.MEMBER_READ)).isTrue();
        assertThat(TenantRole.MEMBER.hasPermission(TenantPermission.MEMBER_INVITE)).isFalse();
        assertThat(TenantRole.KNOWLEDGE_MANAGER.hasPermission(TenantPermission.KNOWLEDGE_MANAGE)).isTrue();
        assertThat(TenantRole.KNOWLEDGE_MANAGER.hasPermission(TenantPermission.APPLICATION_MANAGE)).isTrue();
        assertThat(TenantRole.MEMBER.hasPermission(TenantPermission.APPLICATION_MANAGE)).isFalse();
    }
}
