package com.knowflow.usage.vo;

import java.util.List;

public record UsageStatsVO(
        String range,
        String periodLabel,
        List<UsageKpiVO> kpis,
        List<UsageTrendPointVO> trend,
        List<ModelUsageVO> modelDistribution,
        List<KbUsageVO> kbRanking,
        List<MemberUsageVO> memberRanking,
        UsageQuotaVO quota
) {
}
