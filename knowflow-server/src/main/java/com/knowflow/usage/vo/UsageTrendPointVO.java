package com.knowflow.usage.vo;

public record UsageTrendPointVO(
        String date,
        String label,
        long calls,
        long inputTokens,
        long outputTokens
) {
}
