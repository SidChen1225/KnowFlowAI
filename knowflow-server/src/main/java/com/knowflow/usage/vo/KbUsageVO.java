package com.knowflow.usage.vo;

public record KbUsageVO(
        String kbId,
        String name,
        long calls,
        double percentage
) {
}
