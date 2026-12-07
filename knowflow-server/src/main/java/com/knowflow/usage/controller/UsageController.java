package com.knowflow.usage.controller;

import com.knowflow.common.response.ApiResponse;
import com.knowflow.usage.service.UsageService;
import com.knowflow.usage.vo.UsageStatsVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Usage", description = "AI 用量统计")
@SecurityRequirement(name = "bearerAuth")
@RestController
@RequestMapping("/api/v1/usage")
@RequiredArgsConstructor
public class UsageController {

    private final UsageService usageService;

    @Operation(summary = "用量统计", description = "range=7d|30d|month|quarter")
    @PreAuthorize("hasAuthority('usage:read')")
    @GetMapping("/stats")
    public ApiResponse<UsageStatsVO> stats(
            @RequestParam(defaultValue = "7d") String range
    ) {
        return ApiResponse.success(usageService.stats(range));
    }
}
