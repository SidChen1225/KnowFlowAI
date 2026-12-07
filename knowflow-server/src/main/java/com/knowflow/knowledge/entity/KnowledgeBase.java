package com.knowflow.knowledge.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.knowflow.common.entity.BaseEntity;
import com.knowflow.knowledge.enums.KnowledgeBaseStatus;
import com.knowflow.knowledge.enums.KnowledgeVisibility;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@TableName("knowledge_base")
public class KnowledgeBase extends BaseEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long tenantId;
    private String name;
    private String description;
    private KnowledgeVisibility visibility;
    private String embeddingModel;
    private Integer embeddingDimension;
    private Integer chunkSize;
    private Integer chunkOverlap;
    private KnowledgeBaseStatus status;
    private Long createdBy;
}
