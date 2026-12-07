package com.knowflow.document.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.knowflow.common.entity.BaseEntity;
import lombok.Getter;
import lombok.Setter;

/**
 * Immutable lifecycle audit event. This table is append-only.
 */
@Getter
@Setter
@TableName("document_lifecycle_event")
public class DocumentLifecycleEvent extends BaseEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long tenantId;
    private Long documentGroupId;
    private Long documentId;
    private String eventType;
    private String fromStatus;
    private String toStatus;
    private String actorType;
    private Long actorId;
    private String actorRole;
    private String comment;
    private String metadata;
}
