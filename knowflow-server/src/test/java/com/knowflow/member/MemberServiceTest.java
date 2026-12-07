package com.knowflow.member;

import com.knowflow.auth.mapper.SysRefreshTokenMapper;
import com.knowflow.common.exception.BusinessException;
import com.knowflow.common.exception.ErrorCode;
import com.knowflow.member.dto.UpdateMemberRoleRequest;
import com.knowflow.member.dto.UpdateMemberStatusRequest;
import com.knowflow.member.service.MemberService;
import com.knowflow.settings.mapper.TenantApiKeyMapper;
import com.knowflow.tenant.mapper.SysDepartmentMapper;
import com.knowflow.tenant.context.TenantContext;
import com.knowflow.tenant.context.TenantContextHolder;
import com.knowflow.tenant.entity.SysTenant;
import com.knowflow.tenant.entity.SysTenantMember;
import com.knowflow.tenant.enums.MemberStatus;
import com.knowflow.tenant.enums.TenantRole;
import com.knowflow.tenant.enums.TenantStatus;
import com.knowflow.tenant.mapper.SysTenantMemberMapper;
import com.knowflow.tenant.mapper.SysTenantMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MemberServiceTest {

    @Mock
    private SysTenantMemberMapper memberMapper;

    @Mock
    private SysTenantMapper tenantMapper;

    @Mock
    private SysRefreshTokenMapper refreshTokenMapper;

    @Mock
    private TenantApiKeyMapper apiKeyMapper;

    @Mock
    private SysDepartmentMapper departmentMapper;

    @InjectMocks
    private MemberService memberService;

    @AfterEach
    void clearContext() {
        TenantContextHolder.clear();
    }

    @Test
    void cannotDemoteTheOnlyOwner() {
        TenantContextHolder.set(new TenantContext(
                10L, "Test Tenant", 100L, TenantRole.OWNER, Set.of("member:role"), null
        ));

        SysTenantMember actor = member(1L, 100L, TenantRole.OWNER);
        SysTenantMember onlyOwner = member(9L, 101L, TenantRole.OWNER);
        SysTenant tenant = new SysTenant();
        tenant.setId(10L);
        tenant.setStatus(TenantStatus.ACTIVE);

        when(memberMapper.selectByTenantAndUser(10L, 100L)).thenReturn(actor);
        when(tenantMapper.selectById(10L)).thenReturn(tenant);
        when(memberMapper.selectByIdAndTenant(9L, 10L)).thenReturn(onlyOwner);
        when(tenantMapper.selectByIdForUpdate(10L)).thenReturn(tenant);
        when(memberMapper.countActiveOwners(10L)).thenReturn(1L);

        assertThatThrownBy(() -> memberService.updateRole(
                9L,
                new UpdateMemberRoleRequest(TenantRole.MEMBER)
        ))
                .isInstanceOfSatisfying(BusinessException.class, ex ->
                        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.CONFLICT));
    }

    @Test
    void cannotDisableTheOnlyOwner() {
        TenantContextHolder.set(new TenantContext(
                10L, "Test Tenant", 100L, TenantRole.OWNER, Set.of("member:status"), null
        ));

        SysTenantMember actor = member(1L, 100L, TenantRole.OWNER);
        SysTenantMember onlyOwner = member(9L, 101L, TenantRole.OWNER);
        SysTenant tenant = new SysTenant();
        tenant.setId(10L);
        tenant.setStatus(TenantStatus.ACTIVE);

        when(memberMapper.selectByTenantAndUser(10L, 100L)).thenReturn(actor);
        when(tenantMapper.selectById(10L)).thenReturn(tenant);
        when(memberMapper.selectByIdAndTenant(9L, 10L)).thenReturn(onlyOwner);
        when(tenantMapper.selectByIdForUpdate(10L)).thenReturn(tenant);
        when(memberMapper.countActiveOwners(10L)).thenReturn(1L);

        assertThatThrownBy(() -> memberService.updateStatus(
                9L,
                new UpdateMemberStatusRequest(MemberStatus.DISABLED)
        ))
                .isInstanceOfSatisfying(BusinessException.class, ex ->
                        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.CONFLICT));
    }

    private SysTenantMember member(Long id, Long userId, TenantRole role) {
        SysTenantMember member = new SysTenantMember();
        member.setId(id);
        member.setTenantId(10L);
        member.setUserId(userId);
        member.setRole(role);
        member.setStatus(MemberStatus.ACTIVE);
        return member;
    }
}
