package com.knowflow.tenant.vo;

import com.knowflow.tenant.enums.DepartmentStatus;

public record DepartmentVO(
        Long id,
        Long parentId,
        String name,
        Integer sortOrder,
        DepartmentStatus status
) {
}
