package com.knowflow.document.entity;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.knowflow.common.entity.BaseEntity;
import com.knowflow.document.enums.DocumentStage;
import com.knowflow.document.enums.DocumentStatus;
import lombok.Getter;
import lombok.Setter;

import java.time.OffsetDateTime;

@Getter
@Setter
@TableName("document")
public class Document extends BaseEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long tenantId;
    private Long knowledgeBaseId;
    private String fileName;
    private String fileExt;
    private String mimeType;
    private Long fileSize;
    private String storageKey;
    private String checksumSha256;
    private DocumentStatus status;
    private DocumentStage currentStage;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Integer pageCount;

    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Integer chunkCount;

    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String errorCode;

    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String errorMessage;

    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private OffsetDateTime processedAt;

    private Long createdBy;
}
