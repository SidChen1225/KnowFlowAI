package com.knowflow.document.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.knowflow.common.entity.BaseEntity;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@TableName("document_chunk")
public class DocumentChunk extends BaseEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long tenantId;
    private Long knowledgeBaseId;
    private Long documentId;
    private Integer chunkIndex;
    private Integer pageNumber;
    private String content;
    private Integer tokenCount;
    private String metadata;
    private String embeddingModel;
    private Integer embeddingDimension;
    private String embeddingStatus;
}
