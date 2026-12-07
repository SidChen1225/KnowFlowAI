package com.knowflow.document.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.knowflow.document.entity.DocumentLifecycleEvent;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface DocumentLifecycleEventMapper extends BaseMapper<DocumentLifecycleEvent> {

    @Insert("""
            INSERT INTO document_lifecycle_event (
                tenant_id,
                document_group_id,
                document_id,
                event_type,
                from_status,
                to_status,
                actor_type,
                actor_id,
                actor_role,
                comment,
                metadata,
                created_at,
                updated_at
            ) VALUES (
                #{tenantId},
                #{documentGroupId},
                #{documentId},
                #{eventType},
                #{fromStatus},
                #{toStatus},
                #{actorType},
                #{actorId},
                #{actorRole},
                #{comment},
                CAST(#{metadata} AS jsonb),
                now(),
                now()
            )
            """)
    int insertEvent(
            @Param("tenantId") Long tenantId,
            @Param("documentGroupId") Long documentGroupId,
            @Param("documentId") Long documentId,
            @Param("eventType") String eventType,
            @Param("fromStatus") String fromStatus,
            @Param("toStatus") String toStatus,
            @Param("actorType") String actorType,
            @Param("actorId") Long actorId,
            @Param("actorRole") String actorRole,
            @Param("comment") String comment,
            @Param("metadata") String metadata
    );
}
