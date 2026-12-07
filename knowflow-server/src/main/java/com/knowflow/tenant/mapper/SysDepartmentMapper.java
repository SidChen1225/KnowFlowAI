package com.knowflow.tenant.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.knowflow.tenant.entity.SysDepartment;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface SysDepartmentMapper extends BaseMapper<SysDepartment> {

    @Select("""
            SELECT *
            FROM sys_department
            WHERE tenant_id = #{tenantId}
            ORDER BY sort_order, id
            """)
    List<SysDepartment> selectByTenantId(@Param("tenantId") Long tenantId);

    @Select("""
            SELECT *
            FROM sys_department
            WHERE tenant_id = #{tenantId}
              AND lower(name) = lower(#{name})
            LIMIT 1
            """)
    SysDepartment selectByTenantAndName(
            @Param("tenantId") Long tenantId,
            @Param("name") String name
    );
}
