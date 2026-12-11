package com.finmind.consent.messaging;

import com.finmind.common.messaging.MessagingConstants;
import com.finmind.consent.config.RabbitFoundationConfig;
import com.rabbitmq.client.Channel;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;

/**
 * Durable RabbitMQ consumer for centralized audit.event.v1 ingestion (ADR-008 / A-MCS-07).
 * Uses manual AMQP acknowledgement, 3-tier TTL retry (5s -> 30s -> 120s) for transient errors,
 * and immediate DLQ routing (dlq.consent.audit-events) for malformed/non-retryable payloads.
 */
@Component
public class AuditEventConsumer {

    private static final Logger log = LoggerFactory.getLogger(AuditEventConsumer.class);

    private final AuditEventPersistenceService persistenceService;
    private final RabbitTemplate rabbitTemplate;

    public AuditEventConsumer(AuditEventPersistenceService persistenceService, RabbitTemplate rabbitTemplate) {
        this.persistenceService = persistenceService;
        this.rabbitTemplate = rabbitTemplate;
    }

    @RabbitListener(queues = RabbitFoundationConfig.QUEUE_AUDIT_EVENTS)
    public void onAuditMessage(Message message, Channel channel) throws IOException {
        long deliveryTag = message.getMessageProperties().getDeliveryTag();
        String rawJson = new String(message.getBody(), StandardCharsets.UTF_8);

        try {
            boolean persisted = persistenceService.persistValidatedAuditEvent(rawJson);
            channel.basicAck(deliveryTag, false);
            if (!persisted) {
                log.info("Skipped duplicate audit.event.v1 delivery (idempotent ACK)");
            }
        } catch (AuditEventPersistenceService.NonRetryableAuditPayloadException ex) {
            log.warn("Routing malformed/invalid audit.event.v1 payload directly to DLQ: {}", ex.getMessage());
            channel.basicNack(deliveryTag, false, false);
        } catch (RuntimeException ex) {
            int retryCount = extractRetryCount(message);
            if (retryCount < MessagingConstants.MAX_RETRIES) {
                String retryRoutingKey = resolveRetryQueueRoutingKey(retryCount);
                Message retryMsg = MessageBuilder.fromClonedMessage(message)
                        .setDeliveryMode(MessageDeliveryMode.PERSISTENT)
                        .setHeader(MessagingConstants.HEADER_RETRY_COUNT, retryCount + 1)
                        .build();
                rabbitTemplate.send(MessagingConstants.RETRY_EXCHANGE, retryRoutingKey, retryMsg);
                channel.basicAck(deliveryTag, false);
                log.warn("Scheduled transient retry #{} for audit.event.v1 via {}", retryCount + 1, retryRoutingKey);
            } else {
                log.error("Exhausted {} retries for audit.event.v1; routing to DLQ", MessagingConstants.MAX_RETRIES);
                channel.basicNack(deliveryTag, false, false);
            }
        }
    }

    private static int extractRetryCount(Message message) {
        Object header = message.getMessageProperties().getHeaders().get(MessagingConstants.HEADER_RETRY_COUNT);
        if (header instanceof Number n) {
            return n.intValue();
        }
        if (header instanceof String s) {
            try {
                return Integer.parseInt(s.trim());
            } catch (NumberFormatException ignored) {
                return 0;
            }
        }
        return 0;
    }

    private static String resolveRetryQueueRoutingKey(int currentRetryCount) {
        return switch (currentRetryCount) {
            case 0 -> RabbitFoundationConfig.RETRY_AUDIT_5S;
            case 1 -> RabbitFoundationConfig.RETRY_AUDIT_30S;
            default -> RabbitFoundationConfig.RETRY_AUDIT_120S;
        };
    }
}
