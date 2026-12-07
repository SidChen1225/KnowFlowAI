package com.knowflow.chat.entity;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.knowflow.chat.enums.ConversationStatus;
import com.knowflow.common.entity.BaseEntity;
import lombok.Getter;
import lombok.Setter;

import java.time.OffsetDateTime;

@Getter
@Setter
@TableName("chat_conversation")
public class ChatConversation extends BaseEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long tenantId;
    private Long userId;
    private Long applicationId;
    private String title;
    private ConversationStatus status;

    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private OffsetDateTime lastMessageAt;
}
