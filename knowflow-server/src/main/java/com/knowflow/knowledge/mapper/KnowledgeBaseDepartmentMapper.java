package com.knowflow.knowledge.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.knowflow.knowledge.entity.KnowledgeBaseDepartment;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface KnowledgeBaseDepartmentMapper extends BaseMapper<KnowledgeBaseDepartment> {

    @Select("""
            SELECT department_id
            FROM knowledge_base_department
            WHERE knowledge_base_id = #{knowledgeBaseId}
              AND tenant_id = #{tenantId}
            """)
    List<Long> selectDepartmentIds(
            @Param("knowledgeBaseId") Long knowledgeBaseId,
            @Param("tenantId") Long tenantId
    );

    @Select("""
            SELECT EXISTS (
                SELECT 1
                FROM knowledge_base_department
                WHERE knowledge_base_id = #{knowledgeBaseId}
                  AND department_id = #{departmentId}
                  AND tenant_id = #{tenantId}
            )
            """)
    boolean exists(
            @Param("knowledgeBaseId") Long knowledgeBaseId,
            @Param("departmentId") Long departmentId,
            @Param("tenantId") Long tenantId
    );

    @Delete("""
            DELETE FROM knowledge_base_department
            WHERE knowledge_base_id = #{knowledgeBaseId}
              AND tenant_id = #{tenantId}
            """)
    int deleteByKnowledgeBase(
            @Param("knowledgeBaseId") Long knowledgeBaseId,
            @Param("tenantId") Long tenantId
    );
}
