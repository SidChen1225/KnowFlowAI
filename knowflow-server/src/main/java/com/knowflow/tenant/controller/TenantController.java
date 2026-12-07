package com.knowflow.tenant.controller;

import com.knowflow.auth.vo.WorkspaceVO;
import com.knowflow.common.exception.BusinessException;
import com.knowflow.common.exception.ErrorCode;
import com.knowflow.common.response.ApiResponse;
import com.knowflow.common.security.CustomUserDetails;
import com.knowflow.tenant.dto.TenantCreateRequest;
import com.knowflow.tenant.dto.TenantSwitchRequest;
import com.knowflow.tenant.dto.TenantUpdateRequest;
import com.knowflow.tenant.service.TenantService;
import com.knowflow.tenant.vo.TenantDetailVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Tag(name = "Tenants", description = "企业工作空间")
@SecurityRequirement(name = "bearerAuth")
@RestController
@RequestMapping("/api/v1/tenants")
@RequiredArgsConstructor
public class TenantController {

    private final TenantService tenantService;

    @Operation(summary = "创建工作空间")
    @PostMapping
    public ApiResponse<TenantDetailVO> create(
            Authentication authentication,
            @Valid @RequestBody TenantCreateRequest request
    ) {
        return ApiResponse.success(tenantService.create(requirePrincipal(authentication).getUserId(), request));
    }

    @Operation(summary = "我的工作空间")
    @GetMapping
    public ApiResponse<List<WorkspaceVO>> list(Authentication authentication) {
        return ApiResponse.success(tenantService.list(requirePrincipal(authentication).getUserId()));
    }

    @Operation(summary = "当前工作空间", description = "需要 X-Tenant-Id")
    @GetMapping("/current")
    public ApiResponse<TenantDetailVO> current() {
        return ApiResponse.success(tenantService.current());
    }

    @Operation(summary = "工作空间详情", description = "路径 tenantId 必须与 X-Tenant-Id 一致")
    @GetMapping("/{tenantId:\\d+}")
    public ApiResponse<TenantDetailVO> get(
            Authentication authentication,
            @PathVariable("tenantId") Long tenantId
    ) {
        return ApiResponse.success(tenantService.get(
                requirePrincipal(authentication).getUserId(),
                tenantId
        ));
    }

    @Operation(summary = "修改工作空间名称")
    @PutMapping("/{tenantId:\\d+}")
    public ApiResponse<TenantDetailVO> update(
            Authentication authentication,
            @PathVariable("tenantId") Long tenantId,
            @Valid @RequestBody TenantUpdateRequest request
    ) {
        return ApiResponse.success(tenantService.update(
                requirePrincipal(authentication).getUserId(),
                tenantId,
                request
        ));
    }

    @Operation(summary = "切换工作空间", description = "只校验成员关系并返回角色权限，不重签 Token")
    @PostMapping("/switch")
    public ApiResponse<WorkspaceVO> switchWorkspace(
            Authentication authentication,
            @Valid @RequestBody TenantSwitchRequest request
    ) {
        return ApiResponse.success(tenantService.switchWorkspace(
                requirePrincipal(authentication).getUserId(),
                request.tenantId()
        ));
    }

    private CustomUserDetails requirePrincipal(Authentication authentication) {
        if (authentication == null
                || !(authentication.getPrincipal() instanceof CustomUserDetails principal)
                || principal.getUserId() == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "登录状态无效");
        }
        return principal;
    }
}
