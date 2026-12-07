package com.knowflow.member.controller;

import com.knowflow.common.response.ApiResponse;
import com.knowflow.member.dto.UpdateMemberDepartmentRequest;
import com.knowflow.member.dto.UpdateMemberRoleRequest;
import com.knowflow.member.dto.UpdateMemberStatusRequest;
import com.knowflow.member.service.MemberService;
import com.knowflow.member.vo.MemberVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Tag(name = "Members", description = "企业成员与角色管理")
@SecurityRequirement(name = "bearerAuth")
@RestController
@RequestMapping("/api/v1/tenants/members")
@RequiredArgsConstructor
public class MemberController {

    private final MemberService memberService;

    @Operation(summary = "成员列表", description = "需要 X-Tenant-Id")
    @GetMapping
    public ApiResponse<List<MemberVO>> list() {
        return ApiResponse.success(memberService.list());
    }

    @Operation(summary = "修改成员角色")
    @PutMapping("/{memberId}/role")
    public ApiResponse<MemberVO> updateRole(
            @PathVariable("memberId") Long memberId,
            @Valid @RequestBody UpdateMemberRoleRequest request
    ) {
        return ApiResponse.success(memberService.updateRole(memberId, request));
    }

    @Operation(summary = "启用/停用成员")
    @PutMapping("/{memberId}/status")
    public ApiResponse<MemberVO> updateStatus(
            @PathVariable("memberId") Long memberId,
            @Valid @RequestBody UpdateMemberStatusRequest request
    ) {
        return ApiResponse.success(memberService.updateStatus(memberId, request));
    }

    @Operation(summary = "调整成员部门")
    @PutMapping("/{memberId}/department")
    public ApiResponse<MemberVO> updateDepartment(
            @PathVariable("memberId") Long memberId,
            @RequestBody UpdateMemberDepartmentRequest request
    ) {
        return ApiResponse.success(memberService.updateDepartment(memberId, request));
    }

    @Operation(summary = "移除成员")
    @DeleteMapping("/{memberId}")
    public ApiResponse<Void> remove(@PathVariable("memberId") Long memberId) {
        memberService.remove(memberId);
        return ApiResponse.success();
    }
}
