package com.finmind.expense.messaging;

import com.finmind.common.messaging.EventEnvelope;
import com.finmind.common.security.SecretRedactor;
import com.finmind.common.web.CorrelationIdFilter;
import com.finmind.expense.config.RabbitFoundationConfig;
import com.finmind.expense.domain.OutboxEventEntity;
import com.finmind.expense.repository.OutboxEventRepository;
import com.github.f4b6a3.uuid.UuidCreator;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * Transactional outbox emitter for expense-service (DMD-007).
 * Emits schema-compliant expense.transactions.changed.v1 and audit.event.v1 events atomically.
 */
@Component
public class ExpenseOutboxEmitter {

    public static final String PRODUCER_NAME = "expense-service";

    private final OutboxEventRepository outboxEventRepository;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    public ExpenseOutboxEmitter(
            OutboxEventRepository outboxEventRepository, JsonMapper jsonMapper, Clock clock) {
        this.outboxEventRepository = outboxEventRepository;
        this.jsonMapper = jsonMapper;
        this.clock = clock;
    }

    public void enqueueTransactionsChanged(
            UUID aggregateId,
            UUID userId,
            String changeType,
            Set<String> affectedPeriodsYm,
            Set<String> affectedCurrencies,
            UUID importBatchId,
            int changedRowCount) {
        Instant now = clock.instant();
        UUID eventId = UuidCreator.getTimeOrderedEpoch();
        UUID correlationId = currentCorrelationId();

        List<String> periods = affectedPeriodsYm.stream().sorted().limit(60).toList();
        List<String> currencies = affectedCurrencies.stream().sorted().toList();

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("changeType", changeType);
        payload.put("affectedPeriodsYm", periods);
        payload.put("affectedCurrencies", currencies);
        payload.put("importBatchId", importBatchId != null ? importBatchId.toString() : null);
        payload.put("changedRowCount", Math.max(1, changedRowCount));

        String aggregateType = importBatchId != null ? "IMPORT_BATCH" : "TRANSACTION";
        EventEnvelope<Map<String, Object>> envelope = new EventEnvelope<>(
                eventId,
                RabbitFoundationConfig.RK_EXPENSE_TRANSACTIONS_CHANGED_V1,
                RabbitFoundationConfig.SCHEMA_VERSION_V1,
                now,
                PRODUCER_NAME,
                aggregateType,
                aggregateId,
                userId,
                correlationId,
                null,
                null,
                payload);

        outboxEventRepository.save(new OutboxEventEntity(
                eventId,
                aggregateType,
                aggregateId,
                RabbitFoundationConfig.RK_EXPENSE_TRANSACTIONS_CHANGED_V1,
                RabbitFoundationConfig.RK_EXPENSE_TRANSACTIONS_CHANGED_V1,
                RabbitFoundationConfig.SCHEMA_VERSION_V1,
                correlationId,
                userId,
                jsonMapper.writeValueAsString(envelope),
                now));
    }

    public void enqueueAuditEvent(
            UUID aggregateId,
            UUID userId,
            String actorType,
            String action,
            String resourceType,
            String resourceId,
            String outcome,
            Map<String, Object> metadata) {
        Instant now = clock.instant();
        UUID eventId = UuidCreator.getTimeOrderedEpoch();
        UUID correlationId = currentCorrelationId();

        Map<String, Object> scrubbed = new LinkedHashMap<>();
        if (metadata != null) {
            metadata.forEach((k, v) -> {
                if (k != null && v != null) {
                    scrubbed.put(k, v instanceof String s ? SecretRedactor.redact(s) : v);
                }
            });
        }

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("actorType", actorType);
        payload.put("action", action);
        payload.put("resourceType", resourceType);
        payload.put("resourceId", resourceId);
        payload.put("outcome", outcome);
        payload.put("redactedMetadata", scrubbed);

        EventEnvelope<Map<String, Object>> envelope = new EventEnvelope<>(
                eventId,
                RabbitFoundationConfig.RK_AUDIT_EVENT_V1,
                RabbitFoundationConfig.SCHEMA_VERSION_V1,
                now,
                PRODUCER_NAME,
                resourceType,
                aggregateId,
                userId,
                correlationId,
                null,
                null,
                payload);

        outboxEventRepository.save(new OutboxEventEntity(
                eventId,
                resourceType,
                aggregateId,
                RabbitFoundationConfig.RK_AUDIT_EVENT_V1,
                RabbitFoundationConfig.RK_AUDIT_EVENT_V1,
                RabbitFoundationConfig.SCHEMA_VERSION_V1,
                correlationId,
                userId,
                jsonMapper.writeValueAsString(envelope),
                now));
    }

    public static UUID currentCorrelationId() {
        String raw = MDC.get(CorrelationIdFilter.MDC_KEY);
        if (raw != null && !raw.isBlank()) {
            try {
                return UUID.fromString(raw.trim());
            } catch (IllegalArgumentException ignored) {
                // fall through
            }
        }
        return UuidCreator.getTimeOrderedEpoch();
    }
}
