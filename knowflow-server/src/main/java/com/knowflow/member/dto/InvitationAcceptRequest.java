package com.knowflow.member.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record InvitationAcceptRequest(

        @NotBlank(message = "邀请 Token 不能为空")
        @Size(max = 256, message = "邀请 Token 格式不正确")
        String token
) {
}
