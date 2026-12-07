package com.knowflow.usage.vo;

public record UsageKpiVO(
        String key,
        String label,
        String value,
        String suffix,
        String hint,
        String tone
) {
}
