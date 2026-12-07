package com.knowflow.usage.vo;

public record ModelUsageVO(
        String model,
        String provider,
        long calls,
        long tokens,
        double percentage,
        String color
) {
}
