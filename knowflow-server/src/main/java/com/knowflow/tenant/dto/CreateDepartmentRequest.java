package com.knowflow.tenant.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public record CreateDepartmentRequest(

        @NotBlank(message = "部门名称不能为空")
        @Size(max = 80, message = "部门名称不能超过 80 个字符")
        String name,

        @Positive(message = "parentId 必须为正数")
        Long parentId,

        @Min(value = 0, message = "sortOrder 不能为负数")
        Integer sortOrder
) {
}
