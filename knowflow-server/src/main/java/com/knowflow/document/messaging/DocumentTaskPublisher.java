package com.knowflow.document.messaging;

import com.knowflow.common.config.KnowFlowProperties;
import com.knowflow.document.entity.DocumentTask;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(
        name = "knowflow.processing.transport",
        havingValue = "rabbit",
        matchIfMissing = true
)
public class DocumentTaskPublisher {

    private final RabbitTemplate rabbitTemplate;
    private final KnowFlowProperties properties;

    public PublishResult publish(DocumentTask task, Long knowledgeBaseId) {
        UUID messageId = UUID.randomUUID();
        DocumentTaskMessage message = new DocumentTaskMessage(
                messageId,
                task.getId(),
                task.getTenantId(),
                task.getDocumentId(),
                knowledgeBaseId,
                task.getTaskType(),
                task.getTraceId(),
                OffsetDateTime.now()
        );

        CorrelationData correlation = new CorrelationData(messageId.toString());
        try {
            rabbitTemplate.convertAndSend(
                    DocumentTaskExchange.NAME,
                    DocumentTaskRoutingKey.PROCESS,
                    message,
                    amqpMessage -> {
                        MessageProperties messageProperties =
                                amqpMessage.getMessageProperties();
                        messageProperties.setDeliveryMode(MessageDeliveryMode.PERSISTENT);
                        messageProperties.setMessageId(messageId.toString());
                        messageProperties.setContentType(
                                MessageProperties.CONTENT_TYPE_JSON
                        );
                        messageProperties.setHeader("x-tenant-id", task.getTenantId());
                        messageProperties.setHeader("x-task-id", task.getId());
                        return amqpMessage;
                    },
                    correlation
            );

            CorrelationData.Confirm confirm = correlation.getFuture().get(
                    properties.getProcessing().getRabbit()
                            .getConfirmTimeout().toMillis(),
                    TimeUnit.MILLISECONDS
            );
            if (!confirm.isAck()) {
                return PublishResult.failure(
                        messageId,
                        "Publisher NACK: " + confirm.getReason()
                );
            }
            if (correlation.getReturned() != null) {
                return PublishResult.failure(
                        messageId,
                        "Publisher return: message was not routed to a queue"
                );
            }
            return PublishResult.success(messageId);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return PublishResult.failure(messageId, "Publisher confirm interrupted");
        } catch (Exception ex) {
            log.warn(
                    "Document task publish failed taskId={} documentId={} tenantId={} traceId={}: {}",
                    task.getId(),
                    task.getDocumentId(),
                    task.getTenantId(),
                    task.getTraceId(),
                    ex.getMessage()
            );
            return PublishResult.failure(messageId, safeMessage(ex));
        }
    }

    private String safeMessage(Exception ex) {
        String message = ex.getMessage();
        if (message == null || message.isBlank()) {
            message = ex.getClass().getSimpleName();
        }
        message = message.replaceAll("\\s+", " ").trim();
        return message.length() > 300 ? message.substring(0, 300) : message;
    }

    public record PublishResult(UUID messageId, boolean success, String error) {

        public static PublishResult success(UUID messageId) {
            return new PublishResult(messageId, true, null);
        }

        public static PublishResult failure(UUID messageId, String error) {
            return new PublishResult(messageId, false, error);
        }
    }
}
