package com.knowflow.application.controller;

import com.knowflow.application.dto.ApplicationRequest;
import com.knowflow.application.service.ApplicationService;
import com.knowflow.application.vo.ApplicationVO;
import com.knowflow.common.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Tag(name = "Applications", description = "AI 应用配置与知识库绑定")
@SecurityRequirement(name = "bearerAuth")
@RestController
@RequestMapping("/api/v1/applications")
@RequiredArgsConstructor
public class ApplicationController {

    private final ApplicationService applicationService;

    @Operation(summary = "应用列表", description = "管理者看全部；成员只看已发布")
    @PreAuthorize("hasAuthority('chat:use')")
    @GetMapping
    public ApiResponse<List<ApplicationVO>> list() {
        return ApiResponse.success(applicationService.list());
    }

    @Operation(summary = "应用详情")
    @PreAuthorize("hasAuthority('chat:use')")
    @GetMapping("/{applicationId:\\d+}")
    public ApiResponse<ApplicationVO> get(@PathVariable Long applicationId) {
        return ApiResponse.success(applicationService.get(applicationId));
    }

    @Operation(summary = "创建应用")
    @PreAuthorize("hasAuthority('application:manage')")
    @PostMapping
    public ApiResponse<ApplicationVO> create(@Valid @RequestBody ApplicationRequest request) {
        return ApiResponse.success(applicationService.create(request));
    }

    @Operation(summary = "修改应用")
    @PreAuthorize("hasAuthority('application:manage')")
    @PutMapping("/{applicationId:\\d+}")
    public ApiResponse<ApplicationVO> update(
            @PathVariable Long applicationId,
            @Valid @RequestBody ApplicationRequest request
    ) {
        return ApiResponse.success(applicationService.update(applicationId, request));
    }

    @Operation(summary = "发布/取消发布")
    @PreAuthorize("hasAuthority('application:manage')")
    @PatchMapping("/{applicationId:\\d+}/publish")
    public ApiResponse<ApplicationVO> publish(@PathVariable Long applicationId) {
        return ApiResponse.success(applicationService.togglePublish(applicationId));
    }

    @Operation(summary = "删除应用")
    @PreAuthorize("hasAnyAuthority('ROLE_OWNER','ROLE_ADMIN')")
    @DeleteMapping("/{applicationId:\\d+}")
    public ApiResponse<Void> delete(@PathVariable Long applicationId) {
        applicationService.delete(applicationId);
        return ApiResponse.success();
    }
}
