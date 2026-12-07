package com.knowflow.document.entity;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.knowflow.common.entity.BaseEntity;
import lombok.Getter;
import lombok.Setter;

import java.time.OffsetDateTime;

/**
 * Logical document. Concrete files and processing rows live in {@link Document}.
 */
@Getter
@Setter
@TableName("document_group")
public class DocumentGroup extends BaseEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long tenantId;
    private Long knowledgeBaseId;
    private String title;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Long currentPublishedVersionId;
    private Integer lockVersion;
    private Long createdBy;
    private OffsetDateTime archivedAt;
    private OffsetDateTime deletedAt;
    private Long legacyDocumentId;
}
