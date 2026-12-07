package com.knowflow.member.vo;

import com.knowflow.member.enums.InvitationStatus;
import com.knowflow.tenant.enums.TenantRole;

import java.time.OffsetDateTime;

public record InvitationVO(
        Long id,
        String email,
        TenantRole role,
        InvitationStatus status,
        OffsetDateTime expiresAt,
        Long invitedBy,
        OffsetDateTime createdAt,
        /**
         * Only populated in dev/test when knowflow.invitation.expose-token=true.
         */
        String invitationToken
) {
}
