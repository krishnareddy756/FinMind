package com.finmind.identity.messaging;

import com.finmind.common.messaging.MessagingConstants;
import com.finmind.identity.domain.IdentityOutboxEventEntity;
import com.finmind.identity.repository.IdentityOutboxEventRepository;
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
 * Transactional Outbox Relay for identity-service publishing IAM-06 data-rights & audit.event.v1 messages
 * to RabbitMQ with Publisher Confirms (ADR-004 / DMD-007).
 */
@Service
public class IdentityOutboxRelayService {

    private static final Logger log = LoggerFactory.getLogger(IdentityOutboxRelayService.class);

    private final IdentityOutboxEventRepository outboxRepository;
    private final RabbitTemplate rabbitTemplate;
    private final Clock clock;
    private final boolean relayEnabled;

    public IdentityOutboxRelayService(
            IdentityOutboxEventRepository outboxRepository,
            RabbitTemplate rabbitTemplate,
            Clock clock,
            @Value("${finmind.outbox.relay-enabled:true}") boolean relayEnabled) {
        this.outboxRepository = outboxRepository;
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
            log.warn("Identity outbox relay encountered transient broker error; pending events retained in PostgreSQL");
        }
    }

    public int relayPendingBatch() {
        List<IdentityOutboxEventEntity> pending = outboxRepository.findTop50ByStatusOrderByCreatedAtAsc("PENDING");
        int count = 0;
        for (IdentityOutboxEventEntity event : pending) {
            if (publishWithConfirm(event)) {
                event.markPublished(clock.instant());
                outboxRepository.save(event);
                count++;
            } else {
                break;
            }
        }
        return count;
    }

    private boolean publishWithConfirm(IdentityOutboxEventEntity event) {
        CorrelationData correlationData = new CorrelationData(event.getId().toString());
        Message msg = MessageBuilder.withBody(event.getPayload().getBytes(StandardCharsets.UTF_8))
                .setContentType(MessageProperties.CONTENT_TYPE_JSON)
                .setDeliveryMode(MessageDeliveryMode.PERSISTENT)
                .setMessageId(event.getId().toString())
                .setHeader(MessagingConstants.HEADER_CORRELATION_ID, event.getCorrelationId().toString())
                .setHeader(MessagingConstants.HEADER_EVENT_TYPE, event.getEventType())
                .setHeader(MessagingConstants.HEADER_SCHEMA_VERSION, "v1")
                .setHeader(MessagingConstants.HEADER_RETRY_COUNT, 0)
                .build();
        try {
            rabbitTemplate.send(MessagingConstants.EVENTS_EXCHANGE, event.getRoutingKey(), msg, correlationData);
            CorrelationData.Confirm confirm = correlationData.getFuture().get(5, TimeUnit.SECONDS);
            return confirm != null && confirm.ack();
        } catch (Exception ex) {
            log.warn("Identity outbox publish failed for eventId={}; keeping PENDING", event.getId());
            return false;
        }
    }
}
