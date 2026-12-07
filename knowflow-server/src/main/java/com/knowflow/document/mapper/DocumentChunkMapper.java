package com.knowflow.document.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.knowflow.document.entity.DocumentChunk;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface DocumentChunkMapper extends BaseMapper<DocumentChunk> {

    @Delete("""
            DELETE FROM document_chunk
            WHERE document_id = #{documentId}
              AND tenant_id = #{tenantId}
            """)
    int deleteByDocument(
            @Param("documentId") Long documentId,
            @Param("tenantId") Long tenantId
    );

    @Select("""
            SELECT count(*)
            FROM document_chunk
            WHERE document_id = #{documentId}
              AND tenant_id = #{tenantId}
            """)
    long countByDocument(
            @Param("documentId") Long documentId,
            @Param("tenantId") Long tenantId
    );

    @Select("""
            SELECT count(*)
            FROM document_chunk
            WHERE document_id = #{documentId}
              AND tenant_id = #{tenantId}
              AND embedding IS NOT NULL
            """)
    long countEmbeddedByDocument(
            @Param("documentId") Long documentId,
            @Param("tenantId") Long tenantId
    );

    @Update("""
            UPDATE document_chunk
            SET embedding = CAST(#{vector} AS vector),
                embedding_model = #{embeddingModel},
                embedding_dimension = #{embeddingDimension},
                embedding_status = 'READY',
                updated_at = now()
            WHERE id = #{id}
              AND tenant_id = #{tenantId}
            """)
    int updateEmbedding(
            @Param("id") Long id,
            @Param("tenantId") Long tenantId,
            @Param("vector") String vector,
            @Param("embeddingModel") String embeddingModel,
            @Param("embeddingDimension") Integer embeddingDimension
    );
}
