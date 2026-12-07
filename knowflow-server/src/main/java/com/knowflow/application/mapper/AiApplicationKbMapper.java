package com.knowflow.application.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.knowflow.application.entity.AiApplicationKb;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface AiApplicationKbMapper extends BaseMapper<AiApplicationKb> {

    @Select("""
            SELECT knowledge_base_id
            FROM ai_application_kb
            WHERE application_id = #{applicationId}
              AND tenant_id = #{tenantId}
            ORDER BY id
            """)
    List<Long> selectKnowledgeBaseIds(
            @Param("applicationId") Long applicationId,
            @Param("tenantId") Long tenantId
    );

    @Delete("""
            DELETE FROM ai_application_kb
            WHERE application_id = #{applicationId}
              AND tenant_id = #{tenantId}
            """)
    int deleteByApplication(
            @Param("applicationId") Long applicationId,
            @Param("tenantId") Long tenantId
    );
}
