package com.finmind.analytics.messaging;

import com.finmind.analytics.config.RabbitFoundationConfig;
import com.finmind.analytics.messaging.AnalyticsProjectionEventService.NonRetryableEventPayloadException;
import com.finmind.common.messaging.MessagingConstants;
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
 * AMQP listeners for analytics-service with manual acknowledgement, 3-tier TTL retry (5s -> 30s -> 120s),
 * and immediate DLQ routing for malformed or schema-violating messages.
 */
@Component
public class AnalyticsEventConsumers {

    private static final Logger log = LoggerFactory.getLogger(AnalyticsEventConsumers.class);

    private final AnalyticsProjectionEventService eventService;
    private final RabbitTemplate rabbitTemplate;

    public AnalyticsEventConsumers(AnalyticsProjectionEventService eventService, RabbitTemplate rabbitTemplate) {
        this.eventService = eventService;
        this.rabbitTemplate = rabbitTemplate;
    }

    @RabbitListener(queues = RabbitFoundationConfig.QUEUE_EXPENSE_CHANGED)
    public void onExpenseTransactionsChanged(Message message, Channel channel) throws IOException {
        long deliveryTag = message.getMessageProperties().getDeliveryTag();
        String rawJson = new String(message.getBody(), StandardCharsets.UTF_8);
        try {
            eventService.processExpenseTransactionsChanged(rawJson);
            channel.basicAck(deliveryTag, false);
        } catch (NonRetryableEventPayloadException ex) {
            log.warn("Routing invalid expense.transactions.changed.v1 directly to DLQ: {}", ex.getMessage());
            channel.basicNack(deliveryTag, false, false);
        } catch (RuntimeException ex) {
            int retryCount = extractRetryCount(message);
            if (retryCount < MessagingConstants.MAX_RETRIES) {
                String retryKey = resolveExpenseRetryKey(retryCount);
                Message retryMsg = MessageBuilder.fromClonedMessage(message)
                        .setDeliveryMode(MessageDeliveryMode.PERSISTENT)
                        .setHeader(MessagingConstants.HEADER_RETRY_COUNT, retryCount + 1)
                        .build();
                rabbitTemplate.send(MessagingConstants.RETRY_EXCHANGE, retryKey, retryMsg);
                channel.basicAck(deliveryTag, false);
                log.warn("Scheduled retry #{} for expense.transactions.changed.v1 via {}", retryCount + 1, retryKey);
            } else {
                log.error(
                        "Exhausted {} retries for expense.transactions.changed.v1; routing to DLQ",
                        MessagingConstants.MAX_RETRIES);
                channel.basicNack(deliveryTag, false, false);
            }
        }
    }

    @RabbitListener(queues = RabbitFoundationConfig.QUEUE_CONSENT_REVOKED)
    public void onConsentRevoked(Message message, Channel channel) throws IOException {
        long deliveryTag = message.getMessageProperties().getDeliveryTag();
        try {
            eventService.processConsentRevoked(new String(message.getBody(), StandardCharsets.UTF_8));
            channel.basicAck(deliveryTag, false);
        } catch (Exception ex) {
            log.warn("Rejecting malformed consent.revoked.v1 event to DLQ: {}", ex.getMessage());
            channel.basicNack(deliveryTag, false, false);
        }
    }

    @RabbitListener(queues = RabbitFoundationConfig.QUEUE_DATARIGHTS)
    public void onDataRightsEvent(Message message, Channel channel) throws IOException {
        long deliveryTag = message.getMessageProperties().getDeliveryTag();
        try {
            eventService.processDataRightsEvent(new String(message.getBody(), StandardCharsets.UTF_8));
            channel.basicAck(deliveryTag, false);
        } catch (Exception ex) {
            log.warn("Rejecting malformed data-rights event in analytics-service to DLQ: {}", ex.getMessage());
            channel.basicNack(deliveryTag, false, false);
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

    private static String resolveExpenseRetryKey(int currentRetryCount) {
        return switch (currentRetryCount) {
            case 0 -> RabbitFoundationConfig.RETRY_EXPENSE_CHANGED_5S;
            case 1 -> RabbitFoundationConfig.RETRY_EXPENSE_CHANGED_30S;
            default -> RabbitFoundationConfig.RETRY_EXPENSE_CHANGED_120S;
        };
    }
}
