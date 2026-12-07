package com.knowflow.persistence;

import com.knowflow.auth.entity.SysRefreshToken;
import com.knowflow.auth.mapper.SysRefreshTokenMapper;
import com.knowflow.member.entity.SysTenantInvitation;
import com.knowflow.member.enums.InvitationStatus;
import com.knowflow.member.mapper.SysTenantInvitationMapper;
import com.knowflow.tenant.entity.SysDepartment;
import com.knowflow.tenant.entity.SysTenant;
import com.knowflow.tenant.entity.SysTenantMember;
import com.knowflow.tenant.enums.DepartmentStatus;
import com.knowflow.tenant.enums.MemberStatus;
import com.knowflow.tenant.enums.TenantPlan;
import com.knowflow.tenant.enums.TenantRole;
import com.knowflow.tenant.enums.TenantStatus;
import com.knowflow.tenant.mapper.SysDepartmentMapper;
import com.knowflow.tenant.mapper.SysTenantMapper;
import com.knowflow.tenant.mapper.SysTenantMemberMapper;
import com.knowflow.tenant.mapper.WorkspaceMembershipRow;
import com.knowflow.user.entity.SysUser;
import com.knowflow.user.enums.UserStatus;
import com.knowflow.user.mapper.SysUserMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class Phase2PersistenceIntegrationTest {

    @Autowired
    private SysUserMapper userMapper;

    @Autowired
    private SysTenantMapper tenantMapper;

    @Autowired
    private SysTenantMemberMapper memberMapper;

    @Autowired
    private SysDepartmentMapper departmentMapper;

    @Autowired
    private SysRefreshTokenMapper refreshTokenMapper;

    @Autowired
    private SysTenantInvitationMapper invitationMapper;

    @Autowired
    private org.springframework.jdbc.core.JdbcTemplate jdbcTemplate;

    @Test
    void v3MigrationIsAppliedAndMetadataIsCorrect() {
        Integer v3Count = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM flyway_schema_history WHERE version = '3' AND success = true",
                Integer.class
        );
        assertThat(v3Count).isEqualTo(1);

        String usernameNullable = jdbcTemplate.queryForObject("""
                SELECT is_nullable
                FROM information_schema.columns
                WHERE table_schema = 'public'
                  AND table_name = 'sys_user'
                  AND column_name = 'username'
                """, String.class);
        assertThat(usernameNullable).isEqualTo("NO");

        String refreshTenantNullable = jdbcTemplate.queryForObject("""
                SELECT is_nullable
                FROM information_schema.columns
                WHERE table_schema = 'public'
                  AND table_name = 'sys_refresh_token'
                  AND column_name = 'tenant_id'
                """, String.class);
        assertThat(refreshTenantNullable).isEqualTo("YES");

        String familyNullable = jdbcTemplate.queryForObject("""
                SELECT is_nullable
                FROM information_schema.columns
                WHERE table_schema = 'public'
                  AND table_name = 'sys_refresh_token'
                  AND column_name = 'family_id'
                """, String.class);
        assertThat(familyNullable).isEqualTo("NO");

        Integer usernameCheck = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM pg_constraint WHERE conname = 'ck_sys_user_username_format'",
                Integer.class
        );
        assertThat(usernameCheck).isEqualTo(1);

        String invitationIndex = jdbcTemplate.queryForObject("""
                SELECT indexdef
                FROM pg_indexes
                WHERE schemaname = 'public'
                  AND indexname = 'uk_tenant_invitation_pending_email'
                """, String.class);
        assertThat(invitationIndex)
                .contains("UNIQUE")
                .contains("lower")
                .contains("WHERE")
                .contains("PENDING");
    }

    @Test
    void userLookupIsCaseInsensitiveAndEnumsRoundTrip() {
        SysUser user = newUser();
        user.setEmail("Case.User@Example.com");
        userMapper.insert(user);

        assertThat(user.getId()).isNotNull();
        assertThat(user.getCreatedAt()).isNotNull();

        SysUser byUsername = userMapper.findByAccount(user.getUsername().toUpperCase());
        SysUser byEmail = userMapper.findByAccount("CASE.USER@EXAMPLE.COM");

        assertThat(byUsername).isNotNull();
        assertThat(byUsername.getId()).isEqualTo(user.getId());
        assertThat(byUsername.getStatus()).isEqualTo(UserStatus.ACTIVE);
        assertThat(byEmail).isNotNull();
        assertThat(byEmail.getId()).isEqualTo(user.getId());
        assertThat(byUsername.getPasswordHash()).isEqualTo(user.getPasswordHash());
    }

    @Test
    void tenantMemberDepartmentAndWorkspaceProjectionWorkTogether() {
        SysUser owner = newUser();
        userMapper.insert(owner);

        SysTenant tenant = newTenant(owner);
        tenantMapper.insert(tenant);

        SysDepartment department = new SysDepartment();
        department.setTenantId(tenant.getId());
        department.setName("Engineering");
        department.setSortOrder(0);
        department.setStatus(DepartmentStatus.ACTIVE);
        departmentMapper.insert(department);

        SysTenantMember member = new SysTenantMember();
        member.setTenantId(tenant.getId());
        member.setUserId(owner.getId());
        member.setRole(TenantRole.OWNER);
        member.setStatus(MemberStatus.ACTIVE);
        member.setJoinedAt(OffsetDateTime.now());
        member.setDepartmentId(department.getId());
        memberMapper.insert(member);

        SysTenantMember found = memberMapper.selectByTenantAndUser(tenant.getId(), owner.getId());
        assertThat(found).isNotNull();
        assertThat(found.getRole()).isEqualTo(TenantRole.OWNER);
        assertThat(found.getStatus()).isEqualTo(MemberStatus.ACTIVE);
        assertThat(found.getDepartmentId()).isEqualTo(department.getId());
        assertThat(memberMapper.countActiveOwners(tenant.getId())).isEqualTo(1);

        List<SysDepartment> departments = departmentMapper.selectByTenantId(tenant.getId());
        assertThat(departments).extracting(SysDepartment::getName).containsExactly("Engineering");
        assertThat(departments.getFirst().getStatus()).isEqualTo(DepartmentStatus.ACTIVE);

        assertThat(tenantMapper.selectByIdForUpdate(tenant.getId()).getStatus())
                .isEqualTo(TenantStatus.ACTIVE);

        List<WorkspaceMembershipRow> workspaces =
                memberMapper.selectWorkspacesByUserId(owner.getId());
        assertThat(workspaces).hasSize(1);
        WorkspaceMembershipRow workspace = workspaces.getFirst();
        assertThat(workspace.getTenantId()).isEqualTo(tenant.getId());
        assertThat(workspace.getTenantName()).isEqualTo(tenant.getName());
        assertThat(workspace.getPlan()).isEqualTo(TenantPlan.TEAM);
        assertThat(workspace.getRole()).isEqualTo(TenantRole.OWNER);
        assertThat(workspace.getTenantStatus()).isEqualTo(TenantStatus.ACTIVE);
        assertThat(workspace.getMemberStatus()).isEqualTo(MemberStatus.ACTIVE);
    }

    @Test
    void refreshTokenFamilyCanBeLockedAndRevokedAsAUnit() {
        SysUser user = newUser();
        userMapper.insert(user);

        UUID familyId = UUID.randomUUID();
        OffsetDateTime expiresAt = OffsetDateTime.now().plusDays(1);

        SysRefreshToken first = newRefreshToken(user.getId(), familyId, expiresAt);
        refreshTokenMapper.insert(first);

        assertThat(refreshTokenMapper.existsActiveFamily(user.getId(), familyId)).isTrue();
        assertThat(refreshTokenMapper.lockFamilyRoot(familyId)).isEqualTo(first.getId());

        SysRefreshToken second = newRefreshToken(user.getId(), familyId, expiresAt);
        refreshTokenMapper.insert(second);

        assertThat(refreshTokenMapper.revokeFamily(familyId, "REUSE_DETECTED")).isEqualTo(2);
        assertThat(refreshTokenMapper.existsActiveFamily(user.getId(), familyId)).isFalse();

        SysRefreshToken revoked = refreshTokenMapper.selectByTokenHash(first.getTokenHash());
        assertThat(revoked.getRevokedAt()).isNotNull();
        assertThat(revoked.getRevokedReason()).isEqualTo("REUSE_DETECTED");
        assertThat(revoked.getTenantId()).isNull();
    }

    @Test
    void invitationPendingLookupAndUniqueIndexWork() {
        SysUser inviter = newUser();
        userMapper.insert(inviter);

        SysTenant tenant = newTenant(inviter);
        tenantMapper.insert(tenant);

        SysTenantInvitation invitation = newInvitation(tenant.getId(), inviter.getId(), "Member@Example.com");
        invitationMapper.insert(invitation);

        SysTenantInvitation pending = invitationMapper.selectPendingByTenantAndEmail(
                tenant.getId(), "MEMBER@EXAMPLE.COM"
        );
        assertThat(pending).isNotNull();
        assertThat(pending.getId()).isEqualTo(invitation.getId());
        assertThat(pending.getStatus()).isEqualTo(InvitationStatus.PENDING);

        SysTenantInvitation locked = invitationMapper.selectByTokenHashForUpdate(invitation.getTokenHash());
        assertThat(locked.getId()).isEqualTo(invitation.getId());

        SysTenantInvitation duplicate = newInvitation(tenant.getId(), inviter.getId(), "member@example.com");
        assertThatThrownBy(() -> invitationMapper.insert(duplicate))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    private SysUser newUser() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        SysUser user = new SysUser();
        user.setUsername("u_" + suffix);
        user.setEmail("u_" + suffix + "@example.com");
        user.setPasswordHash("$2a$12$012345678901234567890u0123456789012345678901234567890");
        user.setDisplayName("Test User");
        user.setStatus(UserStatus.ACTIVE);
        return user;
    }

    private SysTenant newTenant(SysUser owner) {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        SysTenant tenant = new SysTenant();
        tenant.setName("Test Workspace " + suffix);
        tenant.setSlug("ws-" + suffix);
        tenant.setPlan(TenantPlan.TEAM);
        tenant.setStatus(TenantStatus.ACTIVE);
        tenant.setOwnerUserId(owner.getId());
        return tenant;
    }

    private SysRefreshToken newRefreshToken(Long userId, UUID familyId, OffsetDateTime expiresAt) {
        SysRefreshToken token = new SysRefreshToken();
        token.setUserId(userId);
        token.setTenantId(null);
        token.setFamilyId(familyId);
        token.setTokenHash(UUID.randomUUID().toString().replace("-", "")
                + UUID.randomUUID().toString().replace("-", ""));
        token.setExpiresAt(expiresAt);
        return token;
    }

    private SysTenantInvitation newInvitation(Long tenantId, Long inviterId, String email) {
        SysTenantInvitation invitation = new SysTenantInvitation();
        invitation.setTenantId(tenantId);
        invitation.setEmail(email);
        invitation.setRole(TenantRole.MEMBER);
        invitation.setTokenHash(UUID.randomUUID().toString().replace("-", "")
                + UUID.randomUUID().toString().replace("-", ""));
        invitation.setInvitedBy(inviterId);
        invitation.setStatus(InvitationStatus.PENDING);
        invitation.setExpiresAt(OffsetDateTime.now().plusHours(72));
        return invitation;
    }
}
