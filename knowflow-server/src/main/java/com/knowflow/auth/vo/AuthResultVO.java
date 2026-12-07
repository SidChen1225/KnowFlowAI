package com.knowflow.auth.vo;

import java.util.List;

public record AuthResultVO(
        String accessToken,
        String refreshToken,
        String tokenType,
        long expiresIn,
        UserInfoVO userInfo,
        List<WorkspaceVO> workspaces
) {
}
