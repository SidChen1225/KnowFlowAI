package com.knowflow.application.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.knowflow.application.enums.ApplicationType;
import com.knowflow.common.entity.BaseEntity;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@TableName("ai_application")
public class AiApplication extends BaseEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long tenantId;
    private String name;
    private ApplicationType type;
    private String description;
    private String systemPrompt;
    private String llmModel;
    private String rerankModel;
    private Boolean published;
    private Long createdBy;
}
