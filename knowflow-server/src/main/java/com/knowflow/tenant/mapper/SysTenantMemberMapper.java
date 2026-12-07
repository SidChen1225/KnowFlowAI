package com.knowflow.tenant.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.knowflow.tenant.entity.SysTenantMember;
import com.knowflow.tenant.enums.TenantRole;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

@Mapper
public interface SysTenantMemberMapper extends BaseMapper<SysTenantMember> {

    @Select("""
            SELECT *
            FROM sys_tenant_member
            WHERE tenant_id = #{tenantId}
              AND user_id = #{userId}
            LIMIT 1
            """)
    SysTenantMember selectByTenantAndUser(
            @Param("tenantId") Long tenantId,
            @Param("userId") Long userId
    );

    @Select("""
            SELECT count(*)
            FROM sys_tenant_member
            WHERE tenant_id = #{tenantId}
              AND role = 'OWNER'
              AND status = 'ACTIVE'
            """)
    long countActiveOwners(@Param("tenantId") Long tenantId);

    /**
     * Accessible workspace summaries for login and /auth/me. Returns only active
     * memberships in active tenants.
     */
    @Select("""
            SELECT t.id AS tenant_id,
                   t.name AS tenant_name,
                   t.slug AS slug,
                   t.plan AS plan,
                   tm.role AS role,
                   tm.status AS member_status,
                   t.status AS tenant_status
            FROM sys_tenant_member tm
            JOIN sys_tenant t ON t.id = tm.tenant_id
            WHERE tm.user_id = #{userId}
              AND tm.status = 'ACTIVE'
              AND t.status = 'ACTIVE'
            ORDER BY tm.joined_at, tm.id
            """)
    List<WorkspaceMembershipRow> selectWorkspacesByUserId(@Param("userId") Long userId);

    @Select("""
            SELECT tm.id,
                   tm.user_id,
                   u.username,
                   u.email,
                   u.display_name,
                   tm.role,
                   tm.status,
                   tm.department_id,
                   tm.joined_at
            FROM sys_tenant_member tm
            JOIN sys_user u ON u.id = tm.user_id
            WHERE tm.tenant_id = #{tenantId}
            ORDER BY tm.joined_at, tm.id
            """)
    List<MemberRow> selectMembersByTenantId(@Param("tenantId") Long tenantId);

    @Select("""
            SELECT tm.id,
                   tm.user_id,
                   u.username,
                   u.email,
                   u.display_name,
                   tm.role,
                   tm.status,
                   tm.department_id,
                   tm.joined_at
            FROM sys_tenant_member tm
            JOIN sys_user u ON u.id = tm.user_id
            WHERE tm.id = #{memberId}
              AND tm.tenant_id = #{tenantId}
            """)
    MemberRow selectMemberByIdAndTenant(
            @Param("memberId") Long memberId,
            @Param("tenantId") Long tenantId
    );

    @Select("""
            SELECT *
            FROM sys_tenant_member
            WHERE id = #{memberId}
              AND tenant_id = #{tenantId}
            """)
    SysTenantMember selectByIdAndTenant(
            @Param("memberId") Long memberId,
            @Param("tenantId") Long tenantId
    );

    @Update("""
            UPDATE sys_tenant_member
            SET role = #{role},
                updated_at = now()
            WHERE id = #{memberId}
              AND tenant_id = #{tenantId}
            """)
    int updateRole(
            @Param("memberId") Long memberId,
            @Param("tenantId") Long tenantId,
            @Param("role") TenantRole role
    );

    @Update("""
            UPDATE sys_tenant_member
            SET status = #{status},
                updated_at = now()
            WHERE id = #{memberId}
              AND tenant_id = #{tenantId}
            """)
    int updateStatus(
            @Param("memberId") Long memberId,
            @Param("tenantId") Long tenantId,
            @Param("status") com.knowflow.tenant.enums.MemberStatus status
    );

    @Update("""
            UPDATE sys_tenant_member
            SET department_id = #{departmentId},
                updated_at = now()
            WHERE id = #{memberId}
              AND tenant_id = #{tenantId}
            """)
    int updateDepartment(
            @Param("memberId") Long memberId,
            @Param("tenantId") Long tenantId,
            @Param("departmentId") Long departmentId
    );

    @Delete("""
            DELETE FROM sys_tenant_member
            WHERE id = #{memberId}
              AND tenant_id = #{tenantId}
            """)
    int deleteByIdAndTenant(
            @Param("memberId") Long memberId,
            @Param("tenantId") Long tenantId
    );
}
