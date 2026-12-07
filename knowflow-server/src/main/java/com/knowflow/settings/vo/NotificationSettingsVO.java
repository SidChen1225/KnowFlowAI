package com.knowflow.settings.vo;

public record NotificationSettingsVO(
        boolean pipelineFailure,
        boolean securityAlert,
        boolean weeklyDigest,
        boolean productUpdate
) {
}
