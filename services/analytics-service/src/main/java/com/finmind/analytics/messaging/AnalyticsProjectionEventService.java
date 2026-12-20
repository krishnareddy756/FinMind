package com.finmind.analytics.messaging;

import com.finmind.analytics.cache.AnalyticsRedisCacheService;
import com.finmind.analytics.config.AnalyticsPolicyProperties;
import com.finmind.analytics.config.RabbitFoundationConfig;
import com.finmind.analytics.domain.DashboardProjectionEntity;
import com.finmind.analytics.domain.ProcessedEventEntity;
import com.finmind.analytics.repository.DashboardProjectionRepository;
import com.finmind.analytics.repository.ProcessedEventRepository;
import com.finmind.common.finance.Money;
import com.finmind.common.finance.PeriodYm;
import com.github.f4b6a3.uuid.UuidCreator;
import java.time.Clock;
import java.time.Instant;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Validates and processes asynchronous events for analytics-service (rabbitmq-event-catalog.md §3).
 * Enforces JSON Schema invariants, processed_events idempotency, out-of-order monotonic guards,
 * and user-scoped Redis ana:* cache invalidation without ever querying expense_db directly.
 */
@Service
public class AnalyticsProjectionEventService {

    private static final Logger log = LoggerFactory.getLogger(AnalyticsProjectionEventService.class);
    private static final Pattern CURRENCY_PATTERN = Pattern.compile("^[A-Z]{3}$");
    private static final Set<String> ALLOWED_CHANGE_TYPES = Set.of(
            "TRANSACTION_CREATED", "TRANSACTION_UPDATED", "TRANSACTION_DELETED", "IMPORT_BATCH_COMMITTED");
    private static final Set<String> ALLOWED_PAYLOAD_FIELDS = Set.of(
            "changeType", "affectedPeriodsYm", "affectedCurrencies", "importBatchId", "changedRowCount");

    public static class NonRetryableEventPayloadException extends RuntimeException {
        public NonRetryableEventPayloadException(String message) {
            super(message);
        }
    }

    private final ProcessedEventRepository processedEventRepository;
    private final DashboardProjectionRepository projectionRepository;
    private final AnalyticsRedisCacheService redisCacheService;
    private final AnalyticsOutboxEmitter outboxEmitter;
    private final AnalyticsPolicyProperties properties;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    public AnalyticsProjectionEventService(
            ProcessedEventRepository processedEventRepository,
            DashboardProjectionRepository projectionRepository,
            AnalyticsRedisCacheService redisCacheService,
            AnalyticsOutboxEmitter outboxEmitter,
            AnalyticsPolicyProperties properties,
            JsonMapper jsonMapper,
            Clock clock) {
        this.processedEventRepository = processedEventRepository;
        this.projectionRepository = projectionRepository;
        this.redisCacheService = redisCacheService;
        this.outboxEmitter = outboxEmitter;
        this.properties = properties;
        this.jsonMapper = jsonMapper;
        this.clock = clock;
    }

    @Transactional
    public boolean processExpenseTransactionsChanged(String rawJson) {
        JsonNode root = parseJsonOrReject(rawJson);

        UUID eventId = requireUuid(root, "eventId");
        String eventType = requireString(root, "eventType");
        if (!RabbitFoundationConfig.RK_EXPENSE_TRANSACTIONS_CHANGED_V1.equals(eventType)) {
            throw new NonRetryableEventPayloadException("Unexpected eventType: " + eventType);
        }
        String schemaVersion = requireString(root, "schemaVersion");
        if (!"v1".equals(schemaVersion)) {
            throw new NonRetryableEventPayloadException("Unsupported schemaVersion: " + schemaVersion);
        }
        String producer = requireString(root, "producer");
        if (!"expense-service".equals(producer)) {
            throw new NonRetryableEventPayloadException("Unexpected producer: " + producer);
        }
        Instant occurredAt = requireInstant(root, "occurredAt");
        requireUuid(root, "aggregateId");
        UUID userId = requireUuid(root, "userId");
        UUID correlationId = requireUuid(root, "correlationId");

        JsonNode payload = root.get("payload");
        if (payload == null || !payload.isObject()) {
            throw new NonRetryableEventPayloadException("Missing or non-object payload.");
        }
        payload.propertyNames().forEach(field -> {
            if (!ALLOWED_PAYLOAD_FIELDS.contains(field)) {
                throw new NonRetryableEventPayloadException("Unknown payload field: " + field);
            }
        });
        for (String req : ALLOWED_PAYLOAD_FIELDS) {
            if (!payload.has(req)) {
                throw new NonRetryableEventPayloadException("Missing required payload field: " + req);
            }
        }

        String changeType = requireString(payload, "changeType");
        if (!ALLOWED_CHANGE_TYPES.contains(changeType)) {
            throw new NonRetryableEventPayloadException("Unsupported changeType: " + changeType);
        }

        JsonNode periodsNode = payload.get("affectedPeriodsYm");
        if (!periodsNode.isArray() || periodsNode.isEmpty() || periodsNode.size() > 60) {
            throw new NonRetryableEventPayloadException("affectedPeriodsYm must contain 1..60 unique YYYY-MM items.");
        }
        Set<String> affectedPeriods = new HashSet<>();
        for (JsonNode p : periodsNode) {
            if (!p.isString()) {
                throw new NonRetryableEventPayloadException("affectedPeriodsYm element must be a string.");
            }
            try {
                PeriodYm ym = new PeriodYm(p.asString());
                if (!affectedPeriods.add(ym.value())) {
                    throw new NonRetryableEventPayloadException("Duplicate period in affectedPeriodsYm: " + ym.value());
                }
            } catch (IllegalArgumentException ex) {
                throw new NonRetryableEventPayloadException("Invalid PeriodYm in affectedPeriodsYm: " + p.asString());
            }
        }

        JsonNode currenciesNode = payload.get("affectedCurrencies");
        if (!currenciesNode.isArray() || currenciesNode.isEmpty()) {
            throw new NonRetryableEventPayloadException("affectedCurrencies must contain at least 1 ISO 4217 code.");
        }
        Set<String> affectedCurrencies = new HashSet<>();
        for (JsonNode c : currenciesNode) {
            if (!c.isString() || !CURRENCY_PATTERN.matcher(c.asString()).matches()) {
                throw new NonRetryableEventPayloadException("Invalid currency in affectedCurrencies.");
            }
            if (!affectedCurrencies.add(c.asString())) {
                throw new NonRetryableEventPayloadException("Duplicate currency in affectedCurrencies.");
            }
        }

        JsonNode importBatchNode = payload.get("importBatchId");
        if (!importBatchNode.isNull()) {
            if (!importBatchNode.isString()) {
                throw new NonRetryableEventPayloadException("importBatchId must be UUID string or null.");
            }
            parseUuidOrReject(importBatchNode.asString(), "importBatchId");
        }

        JsonNode countNode = payload.get("changedRowCount");
        if (!countNode.isIntegralNumber() || countNode.asInt() < 1) {
            throw new NonRetryableEventPayloadException("changedRowCount must be an integer >= 1.");
        }

        if (processedEventRepository.existsById(eventId)) {
            return false;
        }

        Instant now = clock.instant();
        processedEventRepository.save(new ProcessedEventEntity(
                eventId, eventType, "analytics-expense-changed-consumer", correlationId, now));

        // Always flush transient Redis ana:dash:<userId>:* cache keys
        redisCacheService.evictAllForUser(userId);

        // Apply monotonic timestamp guard per (userId, periodYm, reportingCurrency) in analytics_db
        Set<String> targetCurrencies = new HashSet<>(affectedCurrencies);
        targetCurrencies.add(Money.DEFAULT_CURRENCY);

        for (String periodYm : affectedPeriods) {
            for (String curr : targetCurrencies) {
                Optional<DashboardProjectionEntity> existingOpt =
                        projectionRepository.findByUserIdAndPeriodKeyAndReportingCurrency(userId, periodYm, curr);
                if (existingOpt.isPresent()) {
                    DashboardProjectionEntity existing = existingOpt.get();
                    if (existing.getExpenseAsOf() != null && occurredAt.isBefore(existing.getExpenseAsOf())) {
                        log.info(
                                "Ignored out-of-order expense.transactions.changed.v1 projection regression (eventId={}, period={}, occurredAt={}, currentAsOf={})",
                                eventId,
                                periodYm,
                                occurredAt,
                                existing.getExpenseAsOf());
                        continue;
                    }
                    existing.updateProjection(
                            "AVAILABLE",
                            existing.getPortfolioSourceStatus(),
                            true,
                            buildDirtyPayloadJson(eventId, changeType, periodYm, curr, occurredAt),
                            occurredAt,
                            now);
                    projectionRepository.save(existing);
                } else {
                    projectionRepository.save(new DashboardProjectionEntity(
                            UuidCreator.getTimeOrderedEpoch(),
                            userId,
                            periodYm,
                            curr,
                            "AVAILABLE",
                            "UNAVAILABLE",
                            true,
                            buildDirtyPayloadJson(eventId, changeType, periodYm, curr, occurredAt),
                            occurredAt,
                            null,
                            now));
                }
            }
        }
        projectionRepository.flush();
        log.info(
                "Processed expense.transactions.changed.v1 (eventId={}, userId={}, changeType={}, periods={})",
                eventId,
                userId,
                changeType,
                affectedPeriods);
        return true;
    }

    @Transactional
    public boolean processConsentRevoked(String rawJson) {
        JsonNode root = parseJsonOrReject(rawJson);
        UUID eventId = requireUuid(root, "eventId");
        String eventType = requireString(root, "eventType");
        if (!RabbitFoundationConfig.RK_CONSENT_REVOKED_V1.equals(eventType)) {
            throw new NonRetryableEventPayloadException("Unexpected eventType: " + eventType);
        }
        UUID userId = requireUuid(root, "userId");
        UUID correlationId = requireUuid(root, "correlationId");

        if (processedEventRepository.existsById(eventId)) {
            return false;
        }
        Instant now = clock.instant();
        processedEventRepository.save(new ProcessedEventEntity(
                eventId, eventType, "analytics-consent-revoked-consumer", correlationId, now));

        redisCacheService.evictAllForUser(userId);
        for (DashboardProjectionEntity proj : projectionRepository.findByUserId(userId)) {
            proj.updateProjection(
                    proj.getExpenseSourceStatus(),
                    "DISCONNECTED",
                    true,
                    jsonMapper.writeValueAsString(Map.of("refreshRequired", true, "portfolioDisconnectedAt", now.toString())),
                    proj.getExpenseAsOf(),
                    now);
            projectionRepository.save(proj);
        }
        return true;
    }

    @Transactional
    public boolean processDataRightsEvent(String rawJson) {
        JsonNode root = parseJsonOrReject(rawJson);
        UUID eventId = requireUuid(root, "eventId");
        String eventType = requireString(root, "eventType");
        if (!RabbitFoundationConfig.RK_EXPORT_REQUESTED_V1.equals(eventType)
                && !RabbitFoundationConfig.RK_DELETION_REQUESTED_V1.equals(eventType)) {
            throw new NonRetryableEventPayloadException("Unexpected data-rights eventType: " + eventType);
        }
        UUID aggregateId = requireUuid(root, "aggregateId");
        UUID userId = requireUuid(root, "userId");
        UUID correlationId = requireUuid(root, "correlationId");

        if (processedEventRepository.existsById(eventId)) {
            return false;
        }
        Instant now = clock.instant();
        processedEventRepository.save(
                new ProcessedEventEntity(eventId, eventType, "analytics-datarights-consumer", correlationId, now));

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
                        "service", "analytics-service"));
        return true;
    }

    private String buildDirtyPayloadJson(
            UUID eventId, String changeType, String periodYm, String currency, Instant occurredAt) {
        Map<String, Object> marker = new LinkedHashMap<>();
        marker.put("refreshRequired", true);
        marker.put("lastEventId", eventId.toString());
        marker.put("lastChangeType", changeType);
        marker.put("periodYm", periodYm);
        marker.put("currency", currency);
        marker.put("eventOccurredAt", occurredAt.toString());
        return jsonMapper.writeValueAsString(marker);
    }

    private JsonNode parseJsonOrReject(String rawJson) {
        try {
            JsonNode node = jsonMapper.readTree(rawJson);
            if (node == null || !node.isObject()) {
                throw new NonRetryableEventPayloadException("Event envelope must be a JSON object.");
            }
            return node;
        } catch (NonRetryableEventPayloadException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new NonRetryableEventPayloadException("Malformed JSON envelope: " + ex.getMessage());
        }
    }

    private static String requireString(JsonNode node, String field) {
        JsonNode child = node.get(field);
        if (child == null || !child.isString() || child.asString().isBlank()) {
            throw new NonRetryableEventPayloadException("Missing or blank string field: " + field);
        }
        return child.asString();
    }

    private static UUID requireUuid(JsonNode node, String field) {
        return parseUuidOrReject(requireString(node, field), field);
    }

    private static UUID parseUuidOrReject(String raw, String field) {
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException ex) {
            throw new NonRetryableEventPayloadException("Invalid UUID in field " + field);
        }
    }

    private static Instant requireInstant(JsonNode node, String field) {
        String raw = requireString(node, field);
        try {
            return Instant.parse(raw);
        } catch (Exception ex) {
            throw new NonRetryableEventPayloadException("Invalid ISO-8601 instant in field " + field);
        }
    }
}
