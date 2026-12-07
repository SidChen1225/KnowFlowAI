package com.knowflow.knowledge.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.knowflow.knowledge.entity.KnowledgeBase;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface KnowledgeBaseMapper extends BaseMapper<KnowledgeBase> {

    @Select("""
            SELECT *
            FROM knowledge_base
            WHERE tenant_id = #{tenantId}
            ORDER BY updated_at DESC, id DESC
            """)
    List<KnowledgeBase> selectByTenant(@Param("tenantId") Long tenantId);

    @Select("""
            SELECT *
            FROM knowledge_base
            WHERE id = #{id}
              AND tenant_id = #{tenantId}
            """)
    KnowledgeBase selectByIdAndTenant(
            @Param("id") Long id,
            @Param("tenantId") Long tenantId
    );

    @Select("""
            SELECT *
            FROM knowledge_base
            WHERE tenant_id = #{tenantId}
              AND lower(name) = lower(#{name})
            LIMIT 1
            """)
    KnowledgeBase selectByTenantAndName(
            @Param("tenantId") Long tenantId,
            @Param("name") String name
    );
}
