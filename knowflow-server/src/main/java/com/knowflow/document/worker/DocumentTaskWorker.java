package com.knowflow.document.worker;

import com.knowflow.common.config.KnowFlowProperties;
import com.knowflow.document.entity.DocumentTask;
import com.knowflow.document.service.DocumentFailureService;
import com.knowflow.document.service.DocumentPipelineService;
import com.knowflow.document.service.DocumentTaskService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(
        name = "knowflow.processing.transport",
        havingValue = "database"
)
public class DocumentTaskWorker {

    private final DocumentTaskService taskService;
    private final DocumentPipelineService pipelineService;
    private final DocumentFailureService failureService;
    private final KnowFlowProperties properties;

    private final String workerId = "worker-" + UUID.randomUUID();

    @Scheduled(
            fixedDelayString = "${knowflow.processing.worker-interval-ms:2000}",
            initialDelayString = "${knowflow.processing.worker-interval-ms:2000}"
    )
    public void poll() {
        try {
            int recovered = taskService.recoverStale();
            if (recovered > 0) {
                log.warn("Recovered {} stale document tasks", recovered);
            }
            int batch = Math.max(1, properties.getProcessing().getBatchSize());
            for (int i = 0; i < batch; i++) {
                DocumentTask task = taskService.claimNext(workerId);
                if (task == null) {
                    break;
                }
                try {
                    pipelineService.process(task);
                } catch (Exception ex) {
                    log.warn(
                            "Document pipeline failed taskId={} documentId={} tenantId={} traceId={}: {}",
                            task.getId(),
                            task.getDocumentId(),
                            task.getTenantId(),
                            task.getTraceId(),
                            ex.getMessage()
                    );
                    log.debug("Document pipeline failure detail", ex);
                    failureService.markFailure(task, ex);
                }
            }
        } catch (Exception ex) {
            log.error("Document worker poll failed", ex);
        }
    }
}
