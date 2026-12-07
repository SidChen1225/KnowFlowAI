package com.knowflow.tenant.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.knowflow.common.entity.BaseEntity;
import com.knowflow.tenant.enums.DepartmentStatus;
import lombok.Getter;
import lombok.Setter;

/**
 * Tenant department tree. Parent references are protected by a composite tenant FK.
 */
@Getter
@Setter
@TableName("sys_department")
public class SysDepartment extends BaseEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long tenantId;

    private Long parentId;

    private String name;

    private Integer sortOrder;

    private DepartmentStatus status;
}
