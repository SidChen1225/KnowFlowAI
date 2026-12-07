package com.knowflow.ai.integration.springai.controller;

import com.knowflow.ai.integration.springai.dto.SpringAiDemoRequest;
import com.knowflow.ai.integration.springai.dto.SpringAiDemoResponse;
import com.knowflow.ai.integration.springai.service.SpringAiDemoService;
import com.knowflow.common.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Internal Spring AI Demo", description = "Phase 1 isolated Spring AI demo")
@SecurityRequirement(name = "bearerAuth")
@RestController
@RequestMapping("/api/v1/internal/spring-ai/demo")
@Profile("spring-ai-demo")
@RequiredArgsConstructor
public class SpringAiDemoController {

    private final SpringAiDemoService demoService;

    @Operation(summary = "Spring AI ChatClient demo", description = "仅 spring-ai-demo Profile 可用")
    @PreAuthorize("hasAuthority('chat:use')")
    @PostMapping("/chat")
    public ApiResponse<SpringAiDemoResponse> chat(
            @Valid @RequestBody SpringAiDemoRequest request
    ) {
        return ApiResponse.success(demoService.chat(request.message()));
    }
}
