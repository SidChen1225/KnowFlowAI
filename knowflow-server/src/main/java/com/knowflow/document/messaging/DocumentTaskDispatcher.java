package com.knowflow.document.messaging;

import com.knowflow.common.config.KnowFlowProperties;
import com.knowflow.document.entity.Document;
import com.knowflow.document.entity.DocumentTask;
import com.knowflow.document.mapper.DocumentMapper;
import com.knowflow.document.service.DocumentTaskDispatchService;
import com.knowflow.document.service.DocumentTaskService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.util.List;

@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(
        name = "knowflow.processing.transport",
        havingValue = "rabbit",
        matchIfMissing = true
)
public class DocumentTaskDispatcher {

    private final DocumentTaskDispatchService dispatchService;
    private final DocumentTaskService taskService;
    private final DocumentMapper documentMapper;
    private final DocumentTaskPublisher publisher;
    private final KnowFlowProperties properties;

    @Scheduled(
            fixedDelayString = "${knowflow.processing.rabbit.dispatch-interval-ms:1000}"
    )
    public void dispatch() {
        KnowFlowProperties.Processing processing = properties.getProcessing();
        KnowFlowProperties.Rabbit rabbit = processing.getRabbit();
        try {
            int recovered = taskService.recoverStale();
            if (recovered > 0) {
                log.warn("Recovered {} stale document tasks", recovered);
            }
            OffsetDateTime now = OffsetDateTime.now();
            int republished = dispatchService.resetStuckPublished(
                    now.minus(rabbit.getRepublishAfter())
            );
            if (republished > 0) {
                log.warn("Re-queued {} stuck published document tasks", republished);
            }
            List<DocumentTask> candidates = dispatchService.reserveCandidates(
                    Math.max(1, rabbit.getDispatchBatchSize()),
                    now.plus(rabbit.getDispatchLease())
            );
            for (DocumentTask task : candidates) {
                dispatchOne(task, now);
            }
        } catch (Exception ex) {
            log.error("Document task dispatcher failed", ex);
        }
    }

    private void dispatchOne(DocumentTask task, OffsetDateTime now) {
        Document document = documentMapper.selectByIdAndTenant(
                task.getDocumentId(), task.getTenantId()
        );
        if (document == null) {
            log.error(
                    "Cannot dispatch document task without document taskId={} documentId={} tenantId={}",
                    task.getId(), task.getDocumentId(), task.getTenantId()
            );
            markFailure(task, now, "document row is missing");
            return;
        }

        DocumentTaskPublisher.PublishResult result = publisher.publish(
                task, document.getKnowledgeBaseId()
        );
        if (result.success()) {
            dispatchService.markPublished(task.getId(), OffsetDateTime.now());
            log.debug(
                    "Dispatched document task taskId={} documentId={} tenantId={} messageId={}",
                    task.getId(), task.getDocumentId(), task.getTenantId(), result.messageId()
            );
            return;
        }

        OffsetDateTime next = now.plus(backoff(task));
        dispatchService.markPublishFailure(task.getId(), result.error(), next);
        log.warn(
                "Document task dispatch failed taskId={} documentId={} tenantId={} messageId={} error={} nextPublishAt={}",
                task.getId(),
                task.getDocumentId(),
                task.getTenantId(),
                result.messageId(),
                result.error(),
                next
        );
    }

    private void markFailure(DocumentTask task, OffsetDateTime now, String error) {
        dispatchService.markPublishFailure(task.getId(), error, now.plus(backoff(task)));
    }

    private java.time.Duration backoff(DocumentTask task) {
        KnowFlowProperties.Rabbit rabbit = properties.getProcessing().getRabbit();
        int attempts = task.getPublishAttempts() == null
                ? 1
                : Math.max(1, task.getPublishAttempts() + 1);
        long baseMillis = rabbit.getPublishBackoffBase().toMillis();
        long maxMillis = rabbit.getPublishBackoffMax().toMillis();
        long multiplier = 1L << Math.min(attempts - 1, 10);
        long delay = Math.min(maxMillis, baseMillis * multiplier);
        return java.time.Duration.ofMillis(Math.max(1, delay));
    }
}
