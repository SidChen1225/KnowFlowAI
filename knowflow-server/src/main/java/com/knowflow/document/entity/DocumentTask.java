package com.knowflow.document.entity;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.knowflow.common.entity.BaseEntity;
import com.knowflow.document.enums.DocumentStage;
import com.knowflow.document.enums.DocumentTaskStatus;
import com.knowflow.document.enums.DocumentTaskType;
import lombok.Getter;
import lombok.Setter;

import java.time.OffsetDateTime;

@Getter
@Setter
@TableName("document_task")
public class DocumentTask extends BaseEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long tenantId;
    private Long documentId;
    private DocumentTaskType taskType;
    private DocumentTaskStatus status;
    private DocumentStage stage;
    private Integer attempts;
    private Integer maxAttempts;
    private OffsetDateTime availableAt;

    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String lockedBy;

    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private OffsetDateTime lockedAt;

    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String lastError;

    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private OffsetDateTime publishedAt;

    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private OffsetDateTime nextPublishAt;

    private Integer publishAttempts;

    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String lastPublishError;

    private Long lockVersion;

    private String traceId;
}
