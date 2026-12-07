package com.knowflow.settings.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.knowflow.settings.entity.TenantApiKey;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

@Mapper
public interface TenantApiKeyMapper extends BaseMapper<TenantApiKey> {

    @Select("""
            SELECT *
            FROM tenant_api_key
            WHERE tenant_id = #{tenantId}
            ORDER BY created_at DESC, id DESC
            """)
    List<TenantApiKey> selectByTenant(@Param("tenantId") Long tenantId);

    @Select("""
            SELECT *
            FROM tenant_api_key
            WHERE id = #{id}
              AND tenant_id = #{tenantId}
            """)
    TenantApiKey selectByIdAndTenant(
            @Param("id") Long id,
            @Param("tenantId") Long tenantId
    );

    @Update("""
            UPDATE tenant_api_key
            SET revoked_at = now(),
                updated_at = now()
            WHERE id = #{id}
              AND tenant_id = #{tenantId}
              AND revoked_at IS NULL
            """)
    int revoke(
            @Param("id") Long id,
            @Param("tenantId") Long tenantId
    );

    @Select("""
            SELECT *
            FROM tenant_api_key
            WHERE key_hash = #{keyHash}
              AND revoked_at IS NULL
              AND (expires_at IS NULL OR expires_at > now())
            LIMIT 1
            """)
    TenantApiKey selectActiveByHash(@Param("keyHash") String keyHash);

    @Update("""
            UPDATE tenant_api_key
            SET last_used_at = now(),
                call_count = call_count + 1,
                updated_at = now()
            WHERE id = #{id}
              AND revoked_at IS NULL
            """)
    int touch(@Param("id") Long id);

    /**
     * Revoke only the keys a user created inside one tenant. Keys created in other
     * tenants are deliberately untouched.
     */
    @Update("""
            UPDATE tenant_api_key
            SET revoked_at = COALESCE(revoked_at, now()),
                updated_at = now()
            WHERE tenant_id = #{tenantId}
              AND created_by = #{createdBy}
              AND revoked_at IS NULL
            """)
    int revokeActiveByTenantAndCreator(
            @Param("tenantId") Long tenantId,
            @Param("createdBy") Long createdBy
    );
}
