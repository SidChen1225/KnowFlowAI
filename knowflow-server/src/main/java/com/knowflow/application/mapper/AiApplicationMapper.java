package com.knowflow.application.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.knowflow.application.entity.AiApplication;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface AiApplicationMapper extends BaseMapper<AiApplication> {

    @Select("""
            SELECT *
            FROM ai_application
            WHERE tenant_id = #{tenantId}
            ORDER BY updated_at DESC, id DESC
            """)
    List<AiApplication> selectByTenant(@Param("tenantId") Long tenantId);

    @Select("""
            SELECT *
            FROM ai_application
            WHERE id = #{id}
              AND tenant_id = #{tenantId}
            """)
    AiApplication selectByIdAndTenant(
            @Param("id") Long id,
            @Param("tenantId") Long tenantId
    );

    @Select("""
            SELECT *
            FROM ai_application
            WHERE tenant_id = #{tenantId}
              AND lower(name) = lower(#{name})
            LIMIT 1
            """)
    AiApplication selectByTenantAndName(
            @Param("tenantId") Long tenantId,
            @Param("name") String name
    );
}
