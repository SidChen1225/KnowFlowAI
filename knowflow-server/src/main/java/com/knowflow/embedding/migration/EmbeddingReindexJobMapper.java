package com.knowflow.embedding.migration;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.knowflow.document.entity.DocumentChunk;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.OffsetDateTime;
import java.util.List;

@Mapper
public interface EmbeddingReindexJobMapper extends BaseMapper<EmbeddingReindexJob> {

    @Select("""
            SELECT *
            FROM embedding_reindex_job
            WHERE tenant_id = #{tenantId}
              AND knowledge_base_id = #{knowledgeBaseId}
              AND status IN ('PENDING', 'RUNNING', 'PAUSED')
            ORDER BY id DESC
            LIMIT 1
            """)
    EmbeddingReindexJob selectActive(
            @Param("tenantId") Long tenantId,
            @Param("knowledgeBaseId") Long knowledgeBaseId
    );

    @Select("""
            SELECT *
            FROM embedding_reindex_job
            WHERE tenant_id = #{tenantId}
              AND knowledge_base_id = #{knowledgeBaseId}
            ORDER BY id DESC
            LIMIT 1
            """)
    EmbeddingReindexJob selectLatest(
            @Param("tenantId") Long tenantId,
            @Param("knowledgeBaseId") Long knowledgeBaseId
    );

    @Select("""
            SELECT *
            FROM embedding_reindex_job
            WHERE id = #{id}
              AND tenant_id = #{tenantId}
            """)
    EmbeddingReindexJob selectByIdAndTenant(
            @Param("id") Long id,
            @Param("tenantId") Long tenantId
    );

    @Select("""
            SELECT *
            FROM embedding_reindex_job
            WHERE status = 'PENDING'
            ORDER BY id
            LIMIT 1
            FOR UPDATE SKIP LOCKED
            """)
    EmbeddingReindexJob claimNextPending();

    @Select("""
            SELECT count(*)
            FROM document_chunk
            WHERE tenant_id = #{tenantId}
              AND knowledge_base_id = #{knowledgeBaseId}
              AND embedding_model = #{sourceModel}
              AND embedding_status = 'READY'
              AND embedding IS NOT NULL
            """)
    long countSourceChunks(
            @Param("tenantId") Long tenantId,
            @Param("knowledgeBaseId") Long knowledgeBaseId,
            @Param("sourceModel") String sourceModel
    );

    @Select("""
            SELECT *
            FROM document_chunk
            WHERE tenant_id = #{tenantId}
              AND knowledge_base_id = #{knowledgeBaseId}
              AND embedding_model = #{sourceModel}
              AND embedding_status = 'READY'
              AND embedding IS NOT NULL
            ORDER BY id
            LIMIT #{limit}
            """)
    List<DocumentChunk> selectSourceChunks(
            @Param("tenantId") Long tenantId,
            @Param("knowledgeBaseId") Long knowledgeBaseId,
            @Param("sourceModel") String sourceModel,
            @Param("limit") int limit
    );

    @Update("""
            UPDATE document_chunk
            SET embedding = CAST(#{vector} AS vector),
                embedding_model = #{targetModel},
                embedding_dimension = #{targetDimension},
                embedding_status = 'READY',
                updated_at = now()
            WHERE id = #{chunkId}
              AND tenant_id = #{tenantId}
              AND knowledge_base_id = #{knowledgeBaseId}
              AND embedding_model = #{sourceModel}
              AND embedding_status = 'READY'
              AND embedding IS NOT NULL
            """)
    int updateMigratedChunk(
            @Param("chunkId") Long chunkId,
            @Param("tenantId") Long tenantId,
            @Param("knowledgeBaseId") Long knowledgeBaseId,
            @Param("sourceModel") String sourceModel,
            @Param("targetModel") String targetModel,
            @Param("targetDimension") Integer targetDimension,
            @Param("vector") String vector
    );

    @Update("""
            UPDATE embedding_reindex_job
            SET status = 'RUNNING',
                started_at = coalesce(started_at, now()),
                error_message = NULL,
                updated_at = now()
            WHERE id = #{id}
              AND status = 'PENDING'
            """)
    int markRunning(@Param("id") Long id);

    @Update("""
            UPDATE embedding_reindex_job
            SET status = 'COMPLETED',
                error_message = NULL,
                finished_at = now(),
                updated_at = now()
            WHERE id = #{id}
              AND status IN ('PENDING', 'RUNNING', 'PAUSED')
            """)
    int markCompleted(@Param("id") Long id);

    @Update("""
            UPDATE embedding_reindex_job
            SET status = 'FAILED',
                error_message = #{errorMessage},
                finished_at = now(),
                updated_at = now()
            WHERE id = #{id}
              AND status IN ('PENDING', 'RUNNING', 'PAUSED')
            """)
    int markFailed(@Param("id") Long id, @Param("errorMessage") String errorMessage);

    @Update("""
            UPDATE embedding_reindex_job
            SET status = 'PAUSED',
                updated_at = now()
            WHERE id = #{id}
              AND status IN ('PENDING', 'RUNNING')
            """)
    int pause(@Param("id") Long id);

    @Update("""
            UPDATE embedding_reindex_job
            SET status = 'PENDING',
                error_message = NULL,
                updated_at = now()
            WHERE id = #{id}
              AND status = 'PAUSED'
            """)
    int resume(@Param("id") Long id);

    @Update("""
            UPDATE embedding_reindex_job
            SET status = 'PENDING',
                updated_at = now()
            WHERE status = 'RUNNING'
              AND updated_at < #{before}
            """)
    int recoverStaleRunning(@Param("before") OffsetDateTime before);

    @org.apache.ibatis.annotations.Delete("""
            DELETE FROM embedding_reindex_job
            WHERE tenant_id = #{tenantId}
              AND knowledge_base_id = #{knowledgeBaseId}
            """)
    int deleteByKnowledgeBase(
            @Param("tenantId") Long tenantId,
            @Param("knowledgeBaseId") Long knowledgeBaseId
    );

    @Update("""
            UPDATE embedding_reindex_job
            SET processed_chunks = #{processedChunks},
                failed_chunks = #{failedChunks},
                error_message = #{errorMessage},
                updated_at = now()
            WHERE id = #{id}
            """)
    int updateProgress(
            @Param("id") Long id,
            @Param("processedChunks") long processedChunks,
            @Param("failedChunks") long failedChunks,
            @Param("errorMessage") String errorMessage
    );
}
