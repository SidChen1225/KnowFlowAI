package com.knowflow.document.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.knowflow.document.entity.DocumentTask;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.OffsetDateTime;
import java.util.List;

@Mapper
public interface DocumentTaskMapper extends BaseMapper<DocumentTask> {

    @Select("""
            SELECT *
            FROM document_task
            WHERE status = 'PENDING'
              AND available_at <= now()
            ORDER BY available_at, id
            FOR UPDATE SKIP LOCKED
            LIMIT 1
            """)
    DocumentTask claimCandidate();

    @Select("""
            SELECT *
            FROM document_task
            WHERE id = #{id}
              AND tenant_id = #{tenantId}
            """)
    DocumentTask selectByIdAndTenant(
            @Param("id") Long id,
            @Param("tenantId") Long tenantId
    );

    /**
     * Atomic task claim. The status/availability predicates are the primary
     * duplicate-delivery guard; lock_version fences a previous worker after recovery.
     */
    @Update("""
            UPDATE document_task
            SET status = 'PROCESSING',
                locked_by = #{workerId},
                locked_at = now(),
                attempts = attempts + 1,
                lock_version = lock_version + 1,
                updated_at = now()
            WHERE id = #{id}
              AND tenant_id = #{tenantId}
              AND status = 'PENDING'
              AND available_at <= now()
            """)
    int claimById(
            @Param("id") Long id,
            @Param("tenantId") Long tenantId,
            @Param("workerId") String workerId
    );

    @Update("""
            UPDATE document_task
            SET status = 'COMPLETED',
                stage = 'DONE',
                locked_by = NULL,
                locked_at = NULL,
                last_error = NULL,
                next_publish_at = now(),
                updated_at = now()
            WHERE id = #{id}
              AND tenant_id = #{tenantId}
              AND status = 'PROCESSING'
              AND lock_version = #{lockVersion}
            """)
    int completeClaimed(
            @Param("id") Long id,
            @Param("tenantId") Long tenantId,
            @Param("lockVersion") Long lockVersion
    );

    /**
     * Failure updates are fenced too: a stale worker must never overwrite a newer
     * claim, and a retry must be dispatchable again by clearing published_at.
     */
    @Update("""
            UPDATE document_task
            SET status = #{status},
                stage = #{stage},
                available_at = #{availableAt},
                locked_by = NULL,
                locked_at = NULL,
                last_error = #{lastError},
                published_at = NULL,
                next_publish_at = #{nextPublishAt},
                updated_at = now()
            WHERE id = #{id}
              AND tenant_id = #{tenantId}
              AND status = 'PROCESSING'
              AND lock_version = #{lockVersion}
            """)
    int markFailureClaimed(
            @Param("id") Long id,
            @Param("tenantId") Long tenantId,
            @Param("lockVersion") Long lockVersion,
            @Param("status") String status,
            @Param("stage") String stage,
            @Param("availableAt") OffsetDateTime availableAt,
            @Param("lastError") String lastError,
            @Param("nextPublishAt") OffsetDateTime nextPublishAt
    );

    @Update("""
            UPDATE document_task
            SET status = 'PENDING',
                locked_by = NULL,
                locked_at = NULL,
                available_at = now(),
                next_publish_at = now(),
                published_at = NULL,
                lock_version = lock_version + 1,
                last_error = 'stale worker lock recovered',
                updated_at = now()
            WHERE status = 'PROCESSING'
              AND locked_at < #{cutoff}
            """)
    int recoverStale(@Param("cutoff") OffsetDateTime cutoff);

    /**
     * A confirmed publish may still be lost if a broker-side queue was temporarily
     * unavailable or a consumer infrastructure failed before claim. Re-publishing a
     * stuck PENDING task is safe because consumers claim by task id.
     */
    @Update("""
            UPDATE document_task
            SET published_at = NULL,
                next_publish_at = now(),
                updated_at = now()
            WHERE status = 'PENDING'
              AND published_at IS NOT NULL
              AND published_at < #{cutoff}
            """)
    int resetStuckPublished(@Param("cutoff") OffsetDateTime cutoff);

    /**
     * Dispatcher reservation. ForUpdate/SkipLocked is used by the caller; this
     * update extends the dispatch lease so another Dispatcher does not race a slow
     * publisher. A crash simply leaves the task eligible after the lease expires.
     */
    @Select("""
            SELECT *
            FROM document_task
            WHERE status = 'PENDING'
              AND published_at IS NULL
              AND next_publish_at <= now()
              AND available_at <= now()
            ORDER BY next_publish_at, id
            FOR UPDATE SKIP LOCKED
            LIMIT #{limit}
            """)
    List<DocumentTask> lockDispatchCandidates(@Param("limit") int limit);

    @Update("""
            UPDATE document_task
            SET next_publish_at = #{leaseUntil},
                updated_at = now()
            WHERE id = #{id}
              AND status = 'PENDING'
              AND published_at IS NULL
            """)
    int reserveDispatch(
            @Param("id") Long id,
            @Param("leaseUntil") OffsetDateTime leaseUntil
    );

    @Update("""
            UPDATE document_task
            SET published_at = #{publishedAt},
                next_publish_at = #{publishedAt},
                last_publish_error = NULL,
                updated_at = now()
            WHERE id = #{id}
              AND published_at IS NULL
            """)
    int markPublished(
            @Param("id") Long id,
            @Param("publishedAt") OffsetDateTime publishedAt
    );

    @Update("""
            UPDATE document_task
            SET publish_attempts = publish_attempts + 1,
                last_publish_error = #{lastPublishError},
                next_publish_at = #{nextPublishAt},
                updated_at = now()
            WHERE id = #{id}
              AND status = 'PENDING'
              AND published_at IS NULL
            """)
    int markPublishFailure(
            @Param("id") Long id,
            @Param("lastPublishError") String lastPublishError,
            @Param("nextPublishAt") OffsetDateTime nextPublishAt
    );
}
