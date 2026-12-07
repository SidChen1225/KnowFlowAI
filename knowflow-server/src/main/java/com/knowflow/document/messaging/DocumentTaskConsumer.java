package com.knowflow.document.messaging;

import com.knowflow.document.entity.Document;
import com.knowflow.document.entity.DocumentTask;
import com.knowflow.document.mapper.DocumentMapper;
import com.knowflow.document.service.DocumentFailureService;
import com.knowflow.document.service.DocumentPipelineService;
import com.knowflow.document.service.DocumentTaskService;
import com.knowflow.document.service.StaleTaskException;
import com.knowflow.knowledge.entity.KnowledgeBase;
import com.knowflow.knowledge.mapper.KnowledgeBaseMapper;
import com.rabbitmq.client.Channel;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.support.AmqpHeaders;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.UUID;

@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(
        name = "knowflow.processing.transport",
        havingValue = "rabbit",
        matchIfMissing = true
)
public class DocumentTaskConsumer {

    private final DocumentTaskService taskService;
    private final DocumentMapper documentMapper;
    private final KnowledgeBaseMapper knowledgeBaseMapper;
    private final DocumentPipelineService pipelineService;
    private final DocumentFailureService failureService;

    private final String workerId = "rabbit-" + UUID.randomUUID();

    @RabbitListener(
            queues = DocumentTaskQueue.PROCESS,
            containerFactory = "documentTaskListenerContainerFactory"
    )
    public void consume(
            DocumentTaskMessage message,
            Message rawMessage,
            Channel channel,
            @Header(AmqpHeaders.DELIVERY_TAG) long deliveryTag
    ) throws IOException {
        if (message == null || !isWellFormed(message)) {
            log.warn("Rejecting malformed document task message messageId={}",
                    rawMessage.getMessageProperties().getMessageId());
            reject(channel, deliveryTag);
            return;
        }

        DocumentTask task = taskService.findByIdAndTenant(
                message.taskId(), message.tenantId()
        );
        if (task == null) {
            log.warn(
                    "Rejecting document task message with unknown task taskId={} tenantId={} messageId={}",
                    message.taskId(), message.tenantId(), message.messageId()
            );
            reject(channel, deliveryTag);
            return;
        }

        Document document = documentMapper.selectByIdAndTenant(
                message.documentId(), message.tenantId()
        );
        KnowledgeBase knowledgeBase = document == null
                ? null
                : knowledgeBaseMapper.selectByIdAndTenant(
                        document.getKnowledgeBaseId(), message.tenantId()
                );

        if (document == null
                || knowledgeBase == null
                || !message.documentId().equals(task.getDocumentId())
                || !message.knowledgeBaseId().equals(document.getKnowledgeBaseId())
                || !message.taskType().equals(task.getTaskType())) {
            log.warn(
                    "Rejecting inconsistent document task message taskId={} documentId={} tenantId={} kbId={} messageId={}",
                    message.taskId(),
                    message.documentId(),
                    message.tenantId(),
                    message.knowledgeBaseId(),
                    message.messageId()
            );
            reject(channel, deliveryTag);
            return;
        }

        DocumentTask claimed = taskService.claimById(
                task.getId(), task.getTenantId(), workerId
        );
        if (claimed == null) {
            // Already completed, currently owned by another consumer, failed, or
            // waiting for a business retry window. This is the idempotency gate.
            log.debug(
                    "Ignoring duplicate or ineligible document task taskId={} documentId={} tenantId={} messageId={}",
                    task.getId(), task.getDocumentId(), task.getTenantId(), message.messageId()
            );
            channel.basicAck(deliveryTag, false);
            return;
        }

        try {
            pipelineService.process(claimed);
            channel.basicAck(deliveryTag, false);
            log.info(
                    "Document task completed taskId={} documentId={} tenantId={} messageId={}",
                    claimed.getId(), claimed.getDocumentId(), claimed.getTenantId(),
                    message.messageId()
            );
        } catch (StaleTaskException ex) {
            log.warn(
                    "Document task fence lost taskId={} documentId={} tenantId={} messageId={}",
                    claimed.getId(), claimed.getDocumentId(), claimed.getTenantId(),
                    message.messageId()
            );
            channel.basicAck(deliveryTag, false);
        } catch (Exception ex) {
            handleFailure(claimed, message, channel, deliveryTag, ex);
        }
    }

    private void handleFailure(
            DocumentTask task,
            DocumentTaskMessage message,
            Channel channel,
            long deliveryTag,
            Exception failure
    ) throws IOException {
        DocumentFailureService.FailureOutcome outcome;
        try {
            outcome = failureService.markFailure(task, failure);
        } catch (Exception failureUpdateError) {
            log.error(
                    "Failed to persist document task failure taskId={} documentId={} tenantId={} messageId={}",
                    task.getId(), task.getDocumentId(), task.getTenantId(),
                    message.messageId(), failureUpdateError
            );
            channel.basicNack(deliveryTag, false, false);
            return;
        }

        switch (outcome) {
            case RETRY_SCHEDULED -> {
                log.warn(
                        "Document task scheduled for retry taskId={} documentId={} tenantId={} messageId={} error={}",
                        task.getId(), task.getDocumentId(), task.getTenantId(),
                        message.messageId(), safeMessage(failure)
                );
                channel.basicAck(deliveryTag, false);
            }
            case FAILED -> {
                log.error(
                        "Document task exhausted retries taskId={} documentId={} tenantId={} messageId={} error={}",
                        task.getId(), task.getDocumentId(), task.getTenantId(),
                        message.messageId(), safeMessage(failure)
                );
                channel.basicNack(deliveryTag, false, false);
            }
            case STALE -> {
                log.warn(
                        "Ignoring stale failure for document task taskId={} documentId={} tenantId={} messageId={}",
                        task.getId(), task.getDocumentId(), task.getTenantId(),
                        message.messageId()
                );
                channel.basicAck(deliveryTag, false);
            }
        }
    }

    private boolean isWellFormed(DocumentTaskMessage message) {
        return message.messageId() != null
                && message.taskId() != null
                && message.tenantId() != null
                && message.documentId() != null
                && message.knowledgeBaseId() != null
                && message.taskType() != null;
    }

    private void reject(Channel channel, long deliveryTag) throws IOException {
        channel.basicReject(deliveryTag, false);
    }

    private String safeMessage(Exception ex) {
        String message = ex.getMessage();
        if (message == null || message.isBlank()) {
            message = ex.getClass().getSimpleName();
        }
        message = message.replaceAll("\\s+", " ").trim();
        return message.length() > 300 ? message.substring(0, 300) : message;
    }
}
