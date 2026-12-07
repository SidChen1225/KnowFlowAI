package com.knowflow.usage.vo;

public record MemberUsageVO(
        String memberId,
        String name,
        String department,
        String avatar,
        long calls,
        String tokens
) {
}
