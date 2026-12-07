package com.knowflow.auth.vo;

public record TokenPairVO(
        String accessToken,
        String refreshToken,
        String tokenType,
        long expiresIn
) {
}
