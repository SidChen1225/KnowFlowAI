package com.knowflow.usage.vo;

public record UsageQuotaVO(
        long tokensUsed,
        long tokensLimit,
        String storageUsed,
        String storageLimit,
        String resetAt
) {
}
