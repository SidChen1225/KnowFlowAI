package com.knowflow.tenant.controller;

import com.knowflow.common.response.ApiResponse;
import com.knowflow.tenant.dto.CreateDepartmentRequest;
import com.knowflow.tenant.service.DepartmentService;
import com.knowflow.tenant.vo.DepartmentVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Tag(name = "Departments", description = "企业部门基础接口")
@SecurityRequirement(name = "bearerAuth")
@RestController
@RequestMapping("/api/v1/tenants/departments")
@RequiredArgsConstructor
public class DepartmentController {

    private final DepartmentService departmentService;

    @Operation(summary = "部门列表", description = "需要 X-Tenant-Id")
    @GetMapping
    public ApiResponse<List<DepartmentVO>> list() {
        return ApiResponse.success(departmentService.list());
    }

    @Operation(summary = "创建部门")
    @PostMapping
    public ApiResponse<DepartmentVO> create(@Valid @RequestBody CreateDepartmentRequest request) {
        return ApiResponse.success(departmentService.create(request));
    }
}
