package com.finmind.expense.messaging;

import com.finmind.common.messaging.MessagingConstants;
import com.finmind.expense.domain.OutboxEventEntity;
import com.finmind.expense.repository.OutboxEventRepository;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Publishes pending expense-service outbox rows to RabbitMQ with Publisher Confirms (DMD-007).
 */
@Service
@ConditionalOnProperty(name = "finmind.outbox.relay-enabled", havingValue = "true", matchIfMissing = true)
public class ExpenseOutboxRelayService {

    private static final Logger log = LoggerFactory.getLogger(ExpenseOutboxRelayService.class);

    private final OutboxEventRepository outboxEventRepository;
    private final ObjectProvider<RabbitTemplate> rabbitTemplateProvider;
    private final Clock clock;

    public ExpenseOutboxRelayService(
            OutboxEventRepository outboxEventRepository,
            ObjectProvider<RabbitTemplate> rabbitTemplateProvider,
            Clock clock) {
        this.outboxEventRepository = outboxEventRepository;
        this.rabbitTemplateProvider = rabbitTemplateProvider;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${finmind.outbox.poll-delay-ms:500}")
    @Transactional
    public int publishPendingEvents() {
        RabbitTemplate rabbitTemplate = rabbitTemplateProvider.getIfAvailable();
        if (rabbitTemplate == null) {
            return 0;
        }
        List<OutboxEventEntity> pending =
                outboxEventRepository.findByStatusOrderByCreatedAtAsc("PENDING", PageRequest.of(0, 50));
        int publishedCount = 0;
        for (OutboxEventEntity row : pending) {
            try {
                MessageProperties props = new MessageProperties();
                props.setContentType(MessageProperties.CONTENT_TYPE_JSON);
                props.setContentEncoding(StandardCharsets.UTF_8.name());
                props.setDeliveryMode(MessageDeliveryMode.PERSISTENT);
                props.setMessageId(row.getId().toString());
                props.setHeader(MessagingConstants.HEADER_CORRELATION_ID, row.getCorrelationId().toString());
                props.setHeader(MessagingConstants.HEADER_EVENT_TYPE, row.getEventType());
                props.setHeader(MessagingConstants.HEADER_SCHEMA_VERSION, row.getSchemaVersion());
                props.setHeader(MessagingConstants.HEADER_RETRY_COUNT, 0);

                Message message = new Message(row.getPayload().getBytes(StandardCharsets.UTF_8), props);
                CorrelationData confirmData = new CorrelationData(row.getId().toString());
                rabbitTemplate.send(MessagingConstants.EVENTS_EXCHANGE, row.getRoutingKey(), message, confirmData);
                CorrelationData.Confirm confirm = confirmData.getFuture().get(5, TimeUnit.SECONDS);
                if (confirm != null && confirm.ack()) {
                    row.markPublished(clock.instant());
                    outboxEventRepository.save(row);
                    publishedCount++;
                } else {
                    row.recordFailure();
                    outboxEventRepository.save(row);
                    log.warn(
                            "RabbitMQ broker NACKed expense outbox event (eventId={}, routingKey={})",
                            row.getId(),
                            row.getRoutingKey());
                }
            } catch (Exception ex) {
                row.recordFailure();
                outboxEventRepository.save(row);
                log.warn(
                        "Failed to publish expense outbox event (eventId={}, routingKey={}, retryCount={}): {}",
                        row.getId(),
                        row.getRoutingKey(),
                        row.getRetryCount(),
                        ex.getMessage());
            }
        }
        return publishedCount;
    }
}
