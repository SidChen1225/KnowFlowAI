package com.knowflow.document.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.knowflow.document.entity.Document;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface DocumentMapper extends BaseMapper<Document> {

    @Select("""
            SELECT *
            FROM document
            WHERE id = #{id}
              AND tenant_id = #{tenantId}
            """)
    Document selectByIdAndTenant(
            @Param("id") Long id,
            @Param("tenantId") Long tenantId
    );

    @Select("""
            SELECT count(*)
            FROM document
            WHERE knowledge_base_id = #{knowledgeBaseId}
              AND tenant_id = #{tenantId}
            """)
    long countByKnowledgeBase(
            @Param("knowledgeBaseId") Long knowledgeBaseId,
            @Param("tenantId") Long tenantId
    );

    @Select("""
            SELECT count(*)
            FROM document
            WHERE knowledge_base_id = #{knowledgeBaseId}
              AND tenant_id = #{tenantId}
              AND status IN ('PENDING', 'PROCESSING')
            """)
    long countActiveByKnowledgeBase(
            @Param("knowledgeBaseId") Long knowledgeBaseId,
            @Param("tenantId") Long tenantId
    );

    @Select("""
            SELECT storage_key
            FROM document
            WHERE knowledge_base_id = #{knowledgeBaseId}
              AND tenant_id = #{tenantId}
            """)
    List<String> selectStorageKeysByKnowledgeBase(
            @Param("knowledgeBaseId") Long knowledgeBaseId,
            @Param("tenantId") Long tenantId
    );

    @Select("""
            SELECT coalesce(sum(chunk_count), 0)
            FROM document
            WHERE knowledge_base_id = #{knowledgeBaseId}
              AND tenant_id = #{tenantId}
            """)
    long sumChunksByKnowledgeBase(
            @Param("knowledgeBaseId") Long knowledgeBaseId,
            @Param("tenantId") Long tenantId
    );
}
