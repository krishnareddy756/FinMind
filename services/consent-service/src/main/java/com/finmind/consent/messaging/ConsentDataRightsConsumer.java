package com.finmind.consent.messaging;

import com.finmind.consent.config.ConsentPolicyProperties;
import com.finmind.consent.config.RabbitFoundationConfig;
import com.finmind.consent.domain.ProcessedEventEntity;
import com.finmind.consent.repository.ProcessedEventRepository;
import com.rabbitmq.client.Channel;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Consumer for IAM-06 data-rights workflow initiation events on q.consent.datarights (M3 Gate 4).
 * Records durable audit events while keeping actual irreversible deletion & full export execution GATED
 * until OQ-20, OQ-21, and OQ-22 policies receive formal approval.
 */
@Component
public class ConsentDataRightsConsumer {

    private static final Logger log = LoggerFactory.getLogger(ConsentDataRightsConsumer.class);
    private static final String CONSUMER_NAME = "consent-datarights-consumer";

    private final ProcessedEventRepository processedEventRepository;
    private final AuditEventOutboxEmitter auditEmitter;
    private final ConsentPolicyProperties properties;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    public ConsentDataRightsConsumer(
            ProcessedEventRepository processedEventRepository,
            AuditEventOutboxEmitter auditEmitter,
            ConsentPolicyProperties properties,
            JsonMapper jsonMapper,
            Clock clock) {
        this.processedEventRepository = processedEventRepository;
        this.auditEmitter = auditEmitter;
        this.properties = properties;
        this.jsonMapper = jsonMapper;
        this.clock = clock;
    }

    @RabbitListener(queues = RabbitFoundationConfig.QUEUE_DATARIGHTS)
    public void onDataRightsEvent(Message message, Channel channel) throws IOException {
        long deliveryTag = message.getMessageProperties().getDeliveryTag();
        String rawJson = new String(message.getBody(), StandardCharsets.UTF_8);
        try {
            handleIdempotently(rawJson);
            channel.basicAck(deliveryTag, false);
        } catch (IllegalArgumentException ex) {
            log.warn("Invalid IAM-06 data-rights payload routed to DLQ: {}", ex.getMessage());
            channel.basicNack(deliveryTag, false, false);
        }
    }

    @Transactional
    public boolean handleIdempotently(String rawJson) {
        JsonNode root;
        try {
            root = jsonMapper.readTree(rawJson);
        } catch (Exception ex) {
            throw new IllegalArgumentException("Malformed JSON in data-rights message", ex);
        }
        UUID eventId = UUID.fromString(root.path("eventId").asString(""));
        String eventType = root.path("eventType").asString("");
        UUID userId = UUID.fromString(root.path("userId").asString(""));
        UUID correlationId = UUID.fromString(root.path("correlationId").asString(""));
        String requestId = root.path("payload").path("requestId").asString("");

        if (processedEventRepository.existsById(eventId)) {
            return false;
        }
        processedEventRepository.save(
                new ProcessedEventEntity(eventId, eventType, CONSUMER_NAME, correlationId, clock.instant()));

        boolean executionEnabled = properties.getGates().isDataRightsExecutionEnabled();
        auditEmitter.enqueueAuditEvent(
                userId,
                "SYSTEM",
                "DATA_RIGHTS_WORKFLOW_INITIATED",
                "DATA_RIGHTS_REQUEST",
                requestId,
                "SUCCESS",
                correlationId,
                Map.of(
                        "eventType", eventType,
                        "executionGated", !executionEnabled,
                        "policyRefs", "OQ-20,OQ-21,OQ-22"));
        log.info(
                "Recorded gated IAM-06 data-rights workflow event (eventType={}, requestId={}, executionGated={})",
                eventType,
                requestId,
                !executionEnabled);
        return true;
    }
}
