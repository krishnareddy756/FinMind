package com.finmind.analytics.messaging;

import com.finmind.analytics.domain.OutboxEventEntity;
import com.finmind.analytics.repository.OutboxEventRepository;
import com.finmind.common.messaging.MessagingConstants;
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
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@ConditionalOnProperty(name = "finmind.outbox.relay-enabled", havingValue = "true", matchIfMissing = true)
public class AnalyticsOutboxRelayService {

    private static final Logger log = LoggerFactory.getLogger(AnalyticsOutboxRelayService.class);

    private final OutboxEventRepository outboxEventRepository;
    private final RabbitTemplate rabbitTemplate;
    private final Clock clock;

    public AnalyticsOutboxRelayService(
            OutboxEventRepository outboxEventRepository, RabbitTemplate rabbitTemplate, Clock clock) {
        this.outboxEventRepository = outboxEventRepository;
        this.rabbitTemplate = rabbitTemplate;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${finmind.outbox.relay-interval-ms:1000}")
    @Transactional
    public void relayPendingEvents() {
        List<OutboxEventEntity> pending = outboxEventRepository.findTop50ByStatusOrderByCreatedAtAsc("PENDING");
        for (OutboxEventEntity event : pending) {
            try {
                Message amqpMessage = MessageBuilder.withBody(event.getPayload().getBytes(StandardCharsets.UTF_8))
                        .setContentType(MessageProperties.CONTENT_TYPE_JSON)
                        .setDeliveryMode(MessageDeliveryMode.PERSISTENT)
                        .setMessageId(event.getId().toString())
                        .setHeader(MessagingConstants.HEADER_CORRELATION_ID, event.getCorrelationId().toString())
                        .setHeader(MessagingConstants.HEADER_SCHEMA_VERSION, event.getSchemaVersion())
                        .setHeader(MessagingConstants.HEADER_EVENT_TYPE, event.getEventType())
                        .setHeader(MessagingConstants.HEADER_RETRY_COUNT, 0)
                        .build();
                CorrelationData corrData = new CorrelationData(event.getId().toString());
                rabbitTemplate.send(MessagingConstants.EVENTS_EXCHANGE, event.getRoutingKey(), amqpMessage, corrData);
                CorrelationData.Confirm confirm = corrData.getFuture().get(5, TimeUnit.SECONDS);
                if (confirm != null && confirm.ack()) {
                    event.markPublished(clock.instant());
                } else {
                    event.recordFailure();
                }
            } catch (Exception ex) {
                log.warn("Transient failure relaying analytics outbox event {}: {}", event.getId(), ex.getMessage());
                event.recordFailure();
            }
            outboxEventRepository.save(event);
        }
    }
}
