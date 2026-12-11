package com.finmind.expense.messaging;

import com.finmind.expense.config.ExpensePolicyProperties;
import com.finmind.expense.config.RabbitFoundationConfig;
import com.finmind.expense.domain.ProcessedEventEntity;
import com.finmind.expense.repository.ProcessedEventRepository;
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
 * Idempotent consumer for IAM-06 data-rights requests routed to expense-service (Gate 4: strictly gated).
 */
@Component
public class ExpenseDataRightsConsumer {

    private static final Logger log = LoggerFactory.getLogger(ExpenseDataRightsConsumer.class);

    private final ProcessedEventRepository processedEventRepository;
    private final ExpenseOutboxEmitter outboxEmitter;
    private final ExpensePolicyProperties properties;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    public ExpenseDataRightsConsumer(
            ProcessedEventRepository processedEventRepository,
            ExpenseOutboxEmitter outboxEmitter,
            ExpensePolicyProperties properties,
            JsonMapper jsonMapper,
            Clock clock) {
        this.processedEventRepository = processedEventRepository;
        this.outboxEmitter = outboxEmitter;
        this.properties = properties;
        this.jsonMapper = jsonMapper;
        this.clock = clock;
    }

    @RabbitListener(queues = RabbitFoundationConfig.EXPENSE_DATARIGHTS_QUEUE)
    @Transactional
    public void onDataRightsEvent(Message message, Channel channel) throws IOException {
        long deliveryTag = message.getMessageProperties().getDeliveryTag();
        try {
            JsonNode root = jsonMapper.readTree(new String(message.getBody(), StandardCharsets.UTF_8));
            UUID eventId = UUID.fromString(root.path("eventId").asString());
            String eventType = root.path("eventType").asString();
            UUID aggregateId = UUID.fromString(root.path("aggregateId").asString());
            UUID userId = UUID.fromString(root.path("userId").asString());
            UUID correlationId = UUID.fromString(root.path("correlationId").asString());

            if (processedEventRepository.existsById(eventId)) {
                channel.basicAck(deliveryTag, false);
                return;
            }

            processedEventRepository.save(new ProcessedEventEntity(
                    eventId, eventType, "expense-datarights-consumer", correlationId, clock.instant()));

            boolean executionEnabled = properties.getGates().isDataRightsExecutionEnabled();
            outboxEmitter.enqueueAuditEvent(
                    aggregateId,
                    userId,
                    "SYSTEM",
                    "DATA_RIGHTS_WORKFLOW_INITIATED",
                    "DATA_RIGHTS_REQUEST",
                    aggregateId.toString(),
                    "SUCCESS",
                    Map.of(
                            "eventType", eventType,
                            "executionGated", !executionEnabled,
                            "service", "expense-service"));

            log.info(
                    "Recorded gated data-rights request in expense-service (eventType={}, requestId={}, executionGated={})",
                    eventType,
                    aggregateId,
                    !executionEnabled);
            channel.basicAck(deliveryTag, false);
        } catch (Exception ex) {
            log.warn("Rejecting malformed data-rights event to DLQ: {}", ex.getMessage());
            channel.basicNack(deliveryTag, false, false);
        }
    }
}
