package com.knowflow.member.controller;

import com.knowflow.common.exception.BusinessException;
import com.knowflow.common.exception.ErrorCode;
import com.knowflow.common.response.ApiResponse;
import com.knowflow.common.security.CustomUserDetails;
import com.knowflow.member.dto.InvitationAcceptRequest;
import com.knowflow.member.dto.InvitationCreateRequest;
import com.knowflow.member.service.InvitationService;
import com.knowflow.member.vo.InvitationVO;
import com.knowflow.member.vo.MemberVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Tag(name = "Invitations", description = "企业成员邀请")
@SecurityRequirement(name = "bearerAuth")
@RestController
@RequestMapping("/api/v1/tenants/members/invitations")
@RequiredArgsConstructor
public class InvitationController {

    private final InvitationService invitationService;

    @Operation(summary = "创建邀请", description = "需要 X-Tenant-Id；仅 OWNER/ADMIN")
    @PostMapping
    public ApiResponse<InvitationVO> create(@Valid @RequestBody InvitationCreateRequest request) {
        return ApiResponse.success(invitationService.create(request));
    }

    @Operation(summary = "邀请列表")
    @GetMapping
    public ApiResponse<List<InvitationVO>> list() {
        return ApiResponse.success(invitationService.list());
    }

    @Operation(summary = "接受邀请", description = "通过邀请 Token 加入企业，无需 X-Tenant-Id")
    @PostMapping("/accept")
    public ApiResponse<MemberVO> accept(
            Authentication authentication,
            @Valid @RequestBody InvitationAcceptRequest request
    ) {
        CustomUserDetails principal = requirePrincipal(authentication);
        return ApiResponse.success(invitationService.accept(
                principal.getUserId(),
                principal.getEmail(),
                request.token()
        ));
    }

    @Operation(summary = "取消邀请")
    @DeleteMapping("/{invitationId}")
    public ApiResponse<Void> cancel(@PathVariable("invitationId") Long invitationId) {
        invitationService.cancel(invitationId);
        return ApiResponse.success();
    }

    private CustomUserDetails requirePrincipal(Authentication authentication) {
        if (authentication == null
                || !(authentication.getPrincipal() instanceof CustomUserDetails principal)
                || principal.getUserId() == null
                || principal.getEmail() == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "登录状态无效");
        }
        return principal;
    }
}
