package com.knowflow.auth.vo;

import com.knowflow.user.enums.UserStatus;

public record UserInfoVO(
        Long id,
        String username,
        String email,
        String displayName,
        UserStatus status
) {
}
