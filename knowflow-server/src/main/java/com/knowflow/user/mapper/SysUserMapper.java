package com.knowflow.user.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.knowflow.user.entity.SysUser;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.OffsetDateTime;

@Mapper
public interface SysUserMapper extends BaseMapper<SysUser> {

    /**
     * Login lookup. Both columns are normalized by the service, but lower() keeps
     * the query safe for legacy rows and for account values typed with different case.
     */
    @Select("""
            SELECT *
            FROM sys_user
            WHERE lower(username) = lower(#{account})
               OR lower(email) = lower(#{account})
            LIMIT 1
            """)
    SysUser findByAccount(@Param("account") String account);

    @Select("SELECT EXISTS (SELECT 1 FROM sys_user WHERE lower(username) = lower(#{username}))")
    boolean existsByUsername(@Param("username") String username);

    @Select("SELECT EXISTS (SELECT 1 FROM sys_user WHERE lower(email) = lower(#{email}))")
    boolean existsByEmail(@Param("email") String email);

    @Update("""
            UPDATE sys_user
            SET last_login_at = #{lastLoginAt},
                updated_at = now()
            WHERE id = #{id}
            """)
    int updateLastLoginAt(
            @Param("id") Long id,
            @Param("lastLoginAt") OffsetDateTime lastLoginAt
    );
}
