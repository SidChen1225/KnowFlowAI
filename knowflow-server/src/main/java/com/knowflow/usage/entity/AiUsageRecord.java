package com.knowflow.usage.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.knowflow.common.entity.BaseEntity;
import com.knowflow.usage.enums.UsageType;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@TableName("ai_usage_record")
public class AiUsageRecord extends BaseEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long tenantId;
    private Long userId;
    private Long applicationId;
    private Long conversationId;
    private UsageType usageType;
    private String model;
    private Integer inputTokens;
    private Integer outputTokens;
    private Integer totalTokens;
    private Integer latencyMs;
    private Boolean success;
    private String errorCode;
    private String requestId;
}
