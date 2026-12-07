package com.knowflow.chat.controller;

import com.knowflow.chat.dto.ChatRequest;
import com.knowflow.chat.service.ChatStreamService;
import com.knowflow.chat.service.ChatStreamSession;
import com.knowflow.common.exception.BusinessException;
import com.knowflow.common.exception.ErrorCode;
import com.knowflow.common.response.ApiResponse;
import com.knowflow.common.security.CustomUserDetails;
import com.knowflow.knowledge.service.KnowledgeAccessService;
import com.knowflow.tenant.context.TenantContext;
import com.knowflow.tenant.context.TenantContextHolder;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

@Tag(name = "Chat", description = "RAG 检索与 SSE 问答")
@SecurityRequirement(name = "bearerAuth")
@RestController
@RequestMapping("/api/v1/chat")
@RequiredArgsConstructor
public class ChatController {

    private final ChatStreamService chatStreamService;
    private final KnowledgeAccessService accessService;

    @Operation(summary = "SSE 流式问答", description = "需要 X-Tenant-Id；返回 text/event-stream")
    @PreAuthorize("hasAuthority('chat:use')")
    @PostMapping(value = "/stream", produces = {
            MediaType.TEXT_EVENT_STREAM_VALUE,
            MediaType.APPLICATION_JSON_VALUE
    })
    public ResponseEntity<?> stream(
            Authentication authentication,
            @Valid @RequestBody ChatRequest request
    ) {
        TenantContext context = TenantContextHolder.require();
        CustomUserDetails principal = requirePrincipal(authentication);
        KnowledgeAccessService.Actor actor = accessService.requireActor(context);

        final ChatStreamSession session;
        try {
            session = chatStreamService.start(
                    context.tenantId(),
                    principal.getUserId(),
                    actor,
                    request
            );
        } catch (BusinessException ex) {
            // Client Accept is often text/event-stream; return JSON explicitly so
            // content negotiation does not fail with HttpMediaTypeNotAcceptableException.
            return ResponseEntity.status(ex.getErrorCode().getStatus())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(ApiResponse.failure(ex.getErrorCode(), ex.getMessage()));
        }

        StreamingResponseBody body = output -> chatStreamService.write(session, output);
        return ResponseEntity.ok()
                .contentType(MediaType.TEXT_EVENT_STREAM)
                .cacheControl(CacheControl.noCache())
                .header("X-Accel-Buffering", "no")
                .body(body);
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
