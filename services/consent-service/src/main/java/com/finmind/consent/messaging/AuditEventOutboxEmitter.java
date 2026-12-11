package com.finmind.consent.messaging;

import com.finmind.common.messaging.EventEnvelope;
import com.finmind.common.security.SecretRedactor;
import com.finmind.consent.domain.OutboxEventEntity;
import com.finmind.consent.repository.OutboxEventRepository;
import com.github.f4b6a3.uuid.UuidCreator;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * Enqueues schema-compliant audit.event.v1 envelopes into consent_audit_db.outbox_events inside the caller's
 * ACID transaction, scrubbing all metadata values through SecretRedactor (ADR-008, A-MCS-07, A-SEC-10, AC-15).
 */
@Component
public class AuditEventOutboxEmitter {

    public static final String EVENT_AUDIT_V1 = "audit.event.v1";

    private final OutboxEventRepository outboxEventRepository;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    public AuditEventOutboxEmitter(
            OutboxEventRepository outboxEventRepository, JsonMapper jsonMapper, Clock clock) {
        this.outboxEventRepository = outboxEventRepository;
        this.jsonMapper = jsonMapper;
        this.clock = clock;
    }

    public UUID enqueueAuditEvent(
            UUID userId,
            String actorType,
            String action,
            String resourceType,
            String resourceId,
            String outcome,
            UUID correlationId,
            Map<String, Object> metadata) {
        Instant now = clock.instant();
        UUID eventId = UuidCreator.getTimeOrderedEpoch();
        UUID aggregateId = parseUuidOrFallback(resourceId, userId != null ? userId : eventId);

        Map<String, Object> scrubbedMeta = scrubMetadata(metadata);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("actorType", actorType);
        payload.put("action", action);
        payload.put("resourceType", resourceType);
        payload.put("resourceId", resourceId);
        payload.put("outcome", outcome);
        payload.put("redactedMetadata", scrubbedMeta);

        EventEnvelope<Map<String, Object>> envelope = new EventEnvelope<>(
                eventId,
                EVENT_AUDIT_V1,
                EventEnvelope.SCHEMA_VERSION_V1,
                now,
                "consent-service",
                resourceType,
                aggregateId,
                userId,
                correlationId != null ? correlationId : UUID.randomUUID(),
                null,
                null,
                payload);

        outboxEventRepository.save(new OutboxEventEntity(
                eventId,
                resourceType,
                aggregateId,
                EVENT_AUDIT_V1,
                EVENT_AUDIT_V1,
                EventEnvelope.SCHEMA_VERSION_V1,
                envelope.correlationId(),
                userId,
                jsonMapper.writeValueAsString(envelope),
                now));
        return eventId;
    }

    public static Map<String, Object> scrubMetadata(Map<String, Object> raw) {
        Map<String, Object> result = new LinkedHashMap<>();
        if (raw == null || raw.isEmpty()) {
            return result;
        }
        for (Map.Entry<String, Object> entry : raw.entrySet()) {
            String key = entry.getKey();
            if (key == null) {
                continue;
            }
            String lower = key.toLowerCase(java.util.Locale.ROOT);
            if (lower.contains("token")
                    || lower.contains("secret")
                    || lower.contains("password")
                    || lower.contains("dek")
                    || lower.contains("kek")
                    || lower.contains("verifier")
                    || lower.equals("code")
                    || lower.contains("authorization")) {
                result.put(key, "[REDACTED]");
                continue;
            }
            Object val = entry.getValue();
            if (val instanceof String s) {
                result.put(key, SecretRedactor.redact(s));
            } else if (val instanceof Number || val instanceof Boolean || val == null) {
                result.put(key, val);
            } else {
                result.put(key, SecretRedactor.redact(String.valueOf(val)));
            }
        }
        return result;
    }

    private static UUID parseUuidOrFallback(String raw, UUID fallback) {
        if (raw != null && !raw.isBlank()) {
            try {
                return UUID.fromString(raw.trim());
            } catch (IllegalArgumentException ignored) {
                // fallback
            }
        }
        return fallback;
    }
}
