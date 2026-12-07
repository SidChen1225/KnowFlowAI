package com.knowflow.auth.controller;

import com.knowflow.auth.dto.LoginRequest;
import com.knowflow.auth.dto.RefreshRequest;
import com.knowflow.auth.dto.RegisterRequest;
import com.knowflow.auth.service.AuthService;
import com.knowflow.auth.vo.AuthResultVO;
import com.knowflow.auth.vo.MeVO;
import com.knowflow.auth.vo.TokenPairVO;
import com.knowflow.common.exception.BusinessException;
import com.knowflow.common.exception.ErrorCode;
import com.knowflow.common.response.ApiResponse;
import com.knowflow.common.security.CustomUserDetails;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Auth", description = "用户注册与登录")
@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;

    @Operation(summary = "注册", description = "创建用户、默认工作空间并授予 OWNER")
    @SecurityRequirements
    @PostMapping("/register")
    public ApiResponse<AuthResultVO> register(@Valid @RequestBody RegisterRequest request) {
        return ApiResponse.success(authService.register(request));
    }

    @Operation(summary = "登录", description = "支持用户名或邮箱登录，返回 Access/Refresh Token")
    @SecurityRequirements
    @PostMapping("/login")
    public ApiResponse<AuthResultVO> login(@Valid @RequestBody LoginRequest request) {
        return ApiResponse.success(authService.login(request));
    }

    @Operation(summary = "刷新 Token", description = "轮换 Refresh Token，并返回新的 Access/Refresh Token")
    @SecurityRequirements
    @PostMapping("/refresh")
    public ApiResponse<TokenPairVO> refresh(@Valid @RequestBody RefreshRequest request) {
        return ApiResponse.success(authService.refresh(request));
    }

    @Operation(summary = "退出登录", description = "撤销当前登录会话族")
    @SecurityRequirement(name = "bearerAuth")
    @PostMapping("/logout")
    public ApiResponse<Void> logout(Authentication authentication) {
        CustomUserDetails principal = requirePrincipal(authentication);
        if (principal.getSessionId() == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "登录状态无效");
        }
        authService.logout(principal.getUserId(), principal.getSessionId());
        return ApiResponse.success();
    }

    @Operation(summary = "当前用户", description = "返回用户信息和可访问工作空间")
    @SecurityRequirement(name = "bearerAuth")
    @GetMapping("/me")
    public ApiResponse<MeVO> me(Authentication authentication) {
        CustomUserDetails principal = requirePrincipal(authentication);
        return ApiResponse.success(authService.me(principal.getUserId()));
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
