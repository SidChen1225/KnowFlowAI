package com.knowflow.member.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.knowflow.member.entity.SysTenantInvitation;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface SysTenantInvitationMapper extends BaseMapper<SysTenantInvitation> {

    @Select("""
            SELECT *
            FROM sys_tenant_invitation
            WHERE token_hash = #{tokenHash}
            FOR UPDATE
            """)
    SysTenantInvitation selectByTokenHashForUpdate(@Param("tokenHash") String tokenHash);

    @Select("""
            SELECT *
            FROM sys_tenant_invitation
            WHERE tenant_id = #{tenantId}
              AND status = 'PENDING'
              AND lower(email) = lower(#{email})
            ORDER BY created_at DESC, id DESC
            LIMIT 1
            """)
    SysTenantInvitation selectPendingByTenantAndEmail(
            @Param("tenantId") Long tenantId,
            @Param("email") String email
    );

    @Select("""
            SELECT *
            FROM sys_tenant_invitation
            WHERE tenant_id = #{tenantId}
            ORDER BY created_at DESC, id DESC
            """)
    List<SysTenantInvitation> selectByTenantId(@Param("tenantId") Long tenantId);

    @Select("""
            SELECT *
            FROM sys_tenant_invitation
            WHERE id = #{invitationId}
              AND tenant_id = #{tenantId}
            """)
    SysTenantInvitation selectByIdAndTenant(
            @Param("invitationId") Long invitationId,
            @Param("tenantId") Long tenantId
    );
}
