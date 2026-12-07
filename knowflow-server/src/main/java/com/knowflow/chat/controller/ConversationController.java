package com.knowflow.chat.controller;

import com.knowflow.chat.service.ConversationService;
import com.knowflow.chat.vo.ConversationDetailVO;
import com.knowflow.chat.vo.ConversationVO;
import com.knowflow.common.exception.BusinessException;
import com.knowflow.common.exception.ErrorCode;
import com.knowflow.common.response.ApiResponse;
import com.knowflow.common.security.CustomUserDetails;
import com.knowflow.tenant.context.TenantContext;
import com.knowflow.tenant.context.TenantContextHolder;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Tag(name = "Conversations", description = "问答会话")
@SecurityRequirement(name = "bearerAuth")
@RestController
@RequestMapping("/api/v1/chat/conversations")
@RequiredArgsConstructor
public class ConversationController {

    private final ConversationService conversationService;

    @Operation(summary = "我的会话列表")
    @PreAuthorize("hasAuthority('chat:use')")
    @GetMapping
    public ApiResponse<List<ConversationVO>> list(Authentication authentication) {
        Principal principal = principal(authentication);
        return ApiResponse.success(conversationService.list(
                principal.context().tenantId(), principal.userId()
        ));
    }

    @Operation(summary = "新建空会话")
    @PreAuthorize("hasAuthority('chat:use')")
    @PostMapping
    public ApiResponse<ConversationVO> create(Authentication authentication) {
        Principal principal = principal(authentication);
        return ApiResponse.success(conversationService.create(
                principal.context().tenantId(), principal.userId()
        ));
    }

    @Operation(summary = "会话详情与消息")
    @PreAuthorize("hasAuthority('chat:use')")
    @GetMapping("/{conversationId:\\d+}")
    public ApiResponse<ConversationDetailVO> get(
            Authentication authentication,
            @PathVariable Long conversationId
    ) {
        Principal principal = principal(authentication);
        return ApiResponse.success(conversationService.get(
                principal.context().tenantId(), principal.userId(), conversationId
        ));
    }

    @Operation(summary = "删除会话")
    @PreAuthorize("hasAuthority('chat:use')")
    @DeleteMapping("/{conversationId:\\d+}")
    public ApiResponse<Void> delete(
            Authentication authentication,
            @PathVariable Long conversationId
    ) {
        Principal principal = principal(authentication);
        conversationService.delete(
                principal.context().tenantId(), principal.userId(), conversationId
        );
        return ApiResponse.success();
    }

    @Operation(summary = "清空会话消息")
    @PreAuthorize("hasAuthority('chat:use')")
    @DeleteMapping("/{conversationId:\\d+}/messages")
    public ApiResponse<Void> clear(
            Authentication authentication,
            @PathVariable Long conversationId
    ) {
        Principal principal = principal(authentication);
        conversationService.clear(
                principal.context().tenantId(), principal.userId(), conversationId
        );
        return ApiResponse.success();
    }

    private Principal principal(Authentication authentication) {
        if (authentication == null
                || !(authentication.getPrincipal() instanceof CustomUserDetails user)
                || user.getUserId() == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "登录状态无效");
        }
        TenantContext context = TenantContextHolder.require();
        return new Principal(context, user.getUserId());
    }

    private record Principal(TenantContext context, Long userId) {
    }
}
