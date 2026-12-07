package com.knowflow.member.dto;

import com.knowflow.tenant.enums.MemberStatus;
import jakarta.validation.constraints.NotNull;

public record UpdateMemberStatusRequest(
        @NotNull(message = "成员状态不能为空")
        MemberStatus status
) {
}
