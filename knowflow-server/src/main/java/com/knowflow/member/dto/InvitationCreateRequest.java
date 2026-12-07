package com.knowflow.member.dto;

import com.knowflow.tenant.enums.TenantRole;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record InvitationCreateRequest(

        @NotBlank(message = "邀请邮箱不能为空")
        @Email(message = "请输入有效的邮箱地址")
        @Size(max = 160, message = "邮箱长度不能超过 160 位")
        String email,

        @NotNull(message = "邀请角色不能为空")
        TenantRole role
) {
}
