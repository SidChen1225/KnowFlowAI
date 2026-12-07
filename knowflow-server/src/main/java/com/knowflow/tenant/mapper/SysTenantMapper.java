package com.knowflow.tenant.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.knowflow.tenant.entity.SysTenant;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface SysTenantMapper extends BaseMapper<SysTenant> {

    /**
     * Serializes OWNER-count changes for a tenant. Callers must already be in a
     * transaction; the row lock is released on commit/rollback.
     */
    @Select("SELECT * FROM sys_tenant WHERE id = #{id} FOR UPDATE")
    SysTenant selectByIdForUpdate(@Param("id") Long id);
}
