package com.finmind.consent.messaging;

import com.finmind.common.messaging.MessagingConstants;
import com.finmind.consent.domain.OutboxEventEntity;
import com.finmind.consent.repository.OutboxEventRepository;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * Transactional Outbox Relay publishing durable persistent events to RabbitMQ with Publisher Confirms (DMD-007 / ADR-004).
 * Events remain PENDING in PostgreSQL if RabbitMQ is unavailable so audit & consent events are never silently lost.
 */
@Service
public class ConsentOutboxRelayService {

    private static final Logger log = LoggerFactory.getLogger(ConsentOutboxRelayService.class);

    private final OutboxEventRepository outboxEventRepository;
    private final RabbitTemplate rabbitTemplate;
    private final Clock clock;
    private final boolean relayEnabled;

    public ConsentOutboxRelayService(
            OutboxEventRepository outboxEventRepository,
            RabbitTemplate rabbitTemplate,
            Clock clock,
            @Value("${finmind.outbox.relay-enabled:true}") boolean relayEnabled) {
        this.outboxEventRepository = outboxEventRepository;
        this.rabbitTemplate = rabbitTemplate;
        this.clock = clock;
        this.relayEnabled = relayEnabled;
    }

    @Scheduled(fixedDelayString = "${finmind.outbox.poll-delay-ms:1000}")
    public void scheduledRelay() {
        if (!relayEnabled) {
            return;
        }
        try {
            relayPendingBatch();
        } catch (RuntimeException ex) {
            log.warn("Outbox relay encountered transient broker error; pending events retained safely in PostgreSQL");
        }
    }

    public int relayPendingBatch() {
        List<OutboxEventEntity> pending = outboxEventRepository.findTop50ByStatusOrderByCreatedAtAsc("PENDING");
        int publishedCount = 0;
        for (OutboxEventEntity event : pending) {
            if (publishWithConfirm(event)) {
                event.markPublished(clock.instant());
                outboxEventRepository.save(event);
                publishedCount++;
            } else {
                break;
            }
        }
        return publishedCount;
    }

    private boolean publishWithConfirm(OutboxEventEntity event) {
        CorrelationData correlationData = new CorrelationData(event.getId().toString());
        Message message = MessageBuilder.withBody(event.getPayload().getBytes(StandardCharsets.UTF_8))
                .setContentType(MessageProperties.CONTENT_TYPE_JSON)
                .setDeliveryMode(MessageDeliveryMode.PERSISTENT)
                .setMessageId(event.getId().toString())
                .setHeader(MessagingConstants.HEADER_CORRELATION_ID, event.getCorrelationId().toString())
                .setHeader(MessagingConstants.HEADER_EVENT_TYPE, event.getEventType())
                .setHeader(MessagingConstants.HEADER_SCHEMA_VERSION, "v1")
                .setHeader(MessagingConstants.HEADER_RETRY_COUNT, 0)
                .build();
        try {
            rabbitTemplate.send(MessagingConstants.EVENTS_EXCHANGE, event.getRoutingKey(), message, correlationData);
            CorrelationData.Confirm confirm = correlationData.getFuture().get(5, TimeUnit.SECONDS);
            if (confirm != null && confirm.ack()) {
                return true;
            }
            log.warn("RabbitMQ publisher confirm NACK for outbox eventId={}", event.getId());
            return false;
        } catch (Exception ex) {
            log.warn("RabbitMQ publish failed for outbox eventId={}; keeping PENDING for retry", event.getId());
            return false;
        }
    }
}
