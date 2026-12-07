package com.knowflow.chat.entity;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.knowflow.chat.enums.ChatMessageStatus;
import com.knowflow.chat.enums.ChatRole;
import com.knowflow.common.entity.BaseEntity;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@TableName("chat_message")
public class ChatMessage extends BaseEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long tenantId;
    private Long conversationId;
    private ChatRole role;
    private String content;
    private ChatMessageStatus status;
    private String model;
    private Integer inputTokens;
    private Integer outputTokens;
    private Integer latencyMs;

    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String errorMessage;
}
