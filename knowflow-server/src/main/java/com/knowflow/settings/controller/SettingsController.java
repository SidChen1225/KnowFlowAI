package com.knowflow.settings.controller;

import com.knowflow.common.response.ApiResponse;
import com.knowflow.settings.dto.CreateApiKeyRequest;
import com.knowflow.settings.dto.ModelSettingsRequest;
import com.knowflow.settings.service.SettingsService;
import com.knowflow.settings.vo.ApiKeyVO;
import com.knowflow.settings.vo.CreatedApiKeyVO;
import com.knowflow.settings.vo.ModelSettingsVO;
import com.knowflow.settings.vo.NotificationSettingsVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Tag(name = "Settings", description = "模型、API Key 与通知设置")
@SecurityRequirement(name = "bearerAuth")
@RestController
@RequestMapping("/api/v1/settings")
@RequiredArgsConstructor
public class SettingsController {

    private final SettingsService settingsService;

    @Operation(summary = "模型与 RAG 配置")
    @PreAuthorize("hasAuthority('chat:use')")
    @GetMapping("/models")
    public ApiResponse<ModelSettingsVO> getModels() {
        return ApiResponse.success(settingsService.getModels());
    }

    @Operation(summary = "保存模型与 RAG 配置")
    @PreAuthorize("hasAnyAuthority('ROLE_OWNER','ROLE_ADMIN')")
    @PutMapping("/models")
    public ApiResponse<ModelSettingsVO> updateModels(
            @Valid @RequestBody ModelSettingsRequest request
    ) {
        return ApiResponse.success(settingsService.updateModels(request));
    }

    @Operation(summary = "API Key 列表")
    @PreAuthorize("hasAnyAuthority('ROLE_OWNER','ROLE_ADMIN')")
    @GetMapping("/api-keys")
    public ApiResponse<List<ApiKeyVO>> listApiKeys() {
        return ApiResponse.success(settingsService.listApiKeys());
    }

    @Operation(summary = "创建 API Key", description = "完整 Key 只在创建响应出现一次")
    @PreAuthorize("hasAnyAuthority('ROLE_OWNER','ROLE_ADMIN')")
    @PostMapping("/api-keys")
    public ApiResponse<CreatedApiKeyVO> createApiKey(
            @Valid @RequestBody CreateApiKeyRequest request
    ) {
        return ApiResponse.success(settingsService.createApiKey(
                request.name(), request.scopes(), request.expiresAt()
        ));
    }

    @Operation(summary = "吊销 API Key")
    @PreAuthorize("hasAnyAuthority('ROLE_OWNER','ROLE_ADMIN')")
    @DeleteMapping("/api-keys/{id:\\d+}")
    public ApiResponse<Void> revokeApiKey(@PathVariable Long id) {
        settingsService.revokeApiKey(id);
        return ApiResponse.success();
    }

    @Operation(summary = "通知偏好")
    @PreAuthorize("hasAuthority('chat:use')")
    @GetMapping("/notifications")
    public ApiResponse<NotificationSettingsVO> getNotifications() {
        return ApiResponse.success(settingsService.getNotifications());
    }

    @Operation(summary = "保存通知偏好")
    @PreAuthorize("hasAnyAuthority('ROLE_OWNER','ROLE_ADMIN')")
    @PutMapping("/notifications")
    public ApiResponse<NotificationSettingsVO> updateNotifications(
            @RequestBody NotificationSettingsVO request
    ) {
        return ApiResponse.success(settingsService.updateNotifications(request));
    }
}
