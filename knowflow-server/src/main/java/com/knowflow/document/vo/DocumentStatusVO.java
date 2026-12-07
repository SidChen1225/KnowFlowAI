package com.knowflow.document.vo;

import com.knowflow.document.enums.DocumentStage;
import com.knowflow.document.enums.DocumentStatus;

public record DocumentStatusVO(
        Long id,
        DocumentStatus status,
        DocumentStage currentStage,
        int stageStep,
        int progress,
        Integer pageCount,
        Integer chunkCount,
        String errorCode,
        String errorMessage
) {
}
