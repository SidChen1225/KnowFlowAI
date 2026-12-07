package com.knowflow.document.service;

import com.knowflow.document.entity.Document;
import com.knowflow.document.entity.DocumentTask;
import com.knowflow.document.enums.DocumentStage;
import com.knowflow.document.enums.DocumentStatus;
import com.knowflow.document.enums.DocumentTaskStatus;
import com.knowflow.document.mapper.DocumentMapper;
import com.knowflow.document.mapper.DocumentTaskMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;

@Service
@RequiredArgsConstructor
public class DocumentFailureService {

    private final DocumentMapper documentMapper;
    private final DocumentTaskMapper taskMapper;

    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public FailureOutcome markFailure(DocumentTask processedTask, Exception failure) {
        DocumentTask task = taskMapper.selectByIdAndTenant(
                processedTask.getId(), processedTask.getTenantId()
        );
        if (task == null) {
            return FailureOutcome.STALE;
        }
        Document document = documentMapper.selectByIdAndTenant(
                task.getDocumentId(), task.getTenantId()
        );
        if (document == null) {
            return FailureOutcome.STALE;
        }

        String message = safeMessage(failure);
        int attempts = task.getAttempts() == null ? 1 : task.getAttempts();
        int maxAttempts = task.getMaxAttempts() == null ? 3 : task.getMaxAttempts();
        OffsetDateTime now = OffsetDateTime.now();
        Long lockVersion = processedTask.getLockVersion();

        if (attempts < maxAttempts) {
            OffsetDateTime retryAt = now.plusSeconds(5L * attempts);
            int updated = taskMapper.markFailureClaimed(
                    task.getId(),
                    task.getTenantId(),
                    lockVersion,
                    DocumentTaskStatus.PENDING.name(),
                    DocumentStage.UPLOAD.name(),
                    retryAt,
                    message,
                    retryAt
            );
            if (updated != 1) {
                return FailureOutcome.STALE;
            }

            document.setStatus(DocumentStatus.PENDING);
            document.setCurrentStage(DocumentStage.UPLOAD);
            document.setErrorCode("PIPELINE_RETRY");
            document.setErrorMessage(message);
            document.setProcessedAt(null);
            documentMapper.updateById(document);
            return FailureOutcome.RETRY_SCHEDULED;
        }

        int updated = taskMapper.markFailureClaimed(
                task.getId(),
                task.getTenantId(),
                lockVersion,
                DocumentTaskStatus.FAILED.name(),
                task.getStage() == null ? DocumentStage.UPLOAD.name() : task.getStage().name(),
                now,
                message,
                now
        );
        if (updated != 1) {
            return FailureOutcome.STALE;
        }

        document.setStatus(DocumentStatus.FAILED);
        document.setErrorCode("PIPELINE_FAILED");
        document.setErrorMessage(message);
        document.setProcessedAt(now);
        documentMapper.updateById(document);
        return FailureOutcome.FAILED;
    }

    private String safeMessage(Exception failure) {
        String raw = failure.getMessage();
        if (raw == null || raw.isBlank()) {
            raw = failure.getClass().getSimpleName();
        }
        raw = raw.replaceAll("\\s+", " ").trim();
        return raw.length() > 500 ? raw.substring(0, 500) : raw;
    }

    public enum FailureOutcome {
        RETRY_SCHEDULED,
        FAILED,
        STALE
    }
}
