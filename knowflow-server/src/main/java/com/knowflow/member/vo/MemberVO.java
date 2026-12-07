package com.knowflow.member.vo;

import com.knowflow.tenant.enums.MemberStatus;
import com.knowflow.tenant.enums.TenantRole;

import java.time.OffsetDateTime;

public record MemberVO(
        Long id,
        Long userId,
        String username,
        String email,
        String displayName,
        TenantRole role,
        MemberStatus status,
        Long departmentId,
        OffsetDateTime joinedAt
) {
}
