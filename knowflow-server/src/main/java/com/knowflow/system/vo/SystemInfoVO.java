package com.knowflow.system.vo;

import java.time.OffsetDateTime;
import java.util.List;

public record SystemInfoVO(
        String name,
        String version,
        String javaVersion,
        String environment,
        List<String> activeProfiles,
        int embeddingDimension,
        OffsetDateTime serverTime
) {
}
