package com.knowflow.chat.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.knowflow.common.entity.BaseEntity;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;

@Getter
@Setter
@TableName("chat_source")
public class ChatSource extends BaseEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long tenantId;
    private Long messageId;
    private Long knowledgeBaseId;
    private Long documentId;
    private Long chunkId;
    private Long documentGroupId;
    private Integer documentVersionNumber;
    private String documentName;
    private Integer pageNumber;
    private String contentSnippet;
    private BigDecimal relevanceScore;
    private Integer rankNo;
}
