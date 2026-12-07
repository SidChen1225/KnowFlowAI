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
              AND deleted_at IS NULL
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
              AND deleted_at IS NULL
              AND status IN ('PENDING', 'PROCESSING')
            """)
    long countActiveByKnowledgeBase(
            @Param("knowledgeBaseId") Long knowledgeBaseId,
            @Param("tenantId") Long tenantId
    );

    @Select("""
            SELECT *
            FROM document
            WHERE document_group_id = #{groupId}
              AND tenant_id = #{tenantId}
              AND deleted_at IS NULL
            ORDER BY version_number DESC, id DESC
            """)
    List<Document> selectByGroupAndTenant(
            @Param("groupId") Long groupId,
            @Param("tenantId") Long tenantId
    );

    @Select("""
            SELECT count(*)
            FROM document
            WHERE document_group_id = #{groupId}
              AND tenant_id = #{tenantId}
              AND lifecycle_status = 'PUBLISHED'
              AND deleted_at IS NULL
            """)
    long countPublishedByGroup(
            @Param("groupId") Long groupId,
            @Param("tenantId") Long tenantId
    );

    @Select("""
            SELECT count(*)
            FROM document
            WHERE knowledge_base_id = #{knowledgeBaseId}
              AND tenant_id = #{tenantId}
              AND lifecycle_status = 'PUBLISHED'
              AND deleted_at IS NULL
            """)
    long countPublishedByKnowledgeBase(
            @Param("knowledgeBaseId") Long knowledgeBaseId,
            @Param("tenantId") Long tenantId
    );

    @Select("""
            SELECT storage_key
            FROM document
            WHERE knowledge_base_id = #{knowledgeBaseId}
              AND tenant_id = #{tenantId}
              AND deleted_at IS NULL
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
