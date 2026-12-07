package com.knowflow.embedding.migration;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.knowflow.common.entity.BaseEntity;
import lombok.Getter;
import lombok.Setter;

import java.time.OffsetDateTime;

@Getter
@Setter
@TableName("embedding_reindex_job")
public class EmbeddingReindexJob extends BaseEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long tenantId;
    private Long knowledgeBaseId;
    private String sourceEmbeddingModel;
    private String targetEmbeddingModel;
    private Integer targetEmbeddingDimension;
    private Long totalChunks;
    private Long processedChunks;
    private Long failedChunks;
    private String status;
    private String errorMessage;
    private OffsetDateTime startedAt;
    private OffsetDateTime finishedAt;
}
