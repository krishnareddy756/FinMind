package com.finmind.consent.messaging;

import com.finmind.common.security.SecretRedactor;
import com.finmind.consent.domain.AuditEventEntity;
import com.finmind.consent.domain.ProcessedEventEntity;
import com.finmind.consent.repository.AuditEventRepository;
import com.finmind.consent.repository.ProcessedEventRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Transactional, idempotent, secret-scrubbing persistence boundary for centralized audit_events (ADR-008 / A-MCS-07).
 */
@Service
public class AuditEventPersistenceService {

    public static final String CONSUMER_NAME = "consent-audit-consumer";
    private static final Set<String> ALLOWED_ACTORS = Set.of("USER", "SYSTEM", "EXTERNAL_WEBHOOK");
    private static final Set<String> ALLOWED_OUTCOMES = Set.of("SUCCESS", "DENIED", "FAILURE");

    private final AuditEventRepository auditEventRepository;
    private final ProcessedEventRepository processedEventRepository;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    public AuditEventPersistenceService(
            AuditEventRepository auditEventRepository,
            ProcessedEventRepository processedEventRepository,
            JsonMapper jsonMapper,
            Clock clock) {
        this.auditEventRepository = auditEventRepository;
        this.processedEventRepository = processedEventRepository;
        this.jsonMapper = jsonMapper;
        this.clock = clock;
    }

    @Transactional
    public boolean persistValidatedAuditEvent(String rawJson) {
        JsonNode root;
        try {
            root = jsonMapper.readTree(rawJson);
        } catch (Exception ex) {
            throw new NonRetryableAuditPayloadException("Malformed JSON audit message", ex);
        }

        UUID eventId = requireUuid(root, "eventId");
        String eventType = requireText(root, "eventType");
        if (!"audit.event.v1".equals(eventType)) {
            throw new NonRetryableAuditPayloadException("Unexpected eventType: " + eventType);
        }
        String producer = requireText(root, "producer");
        UUID correlationId = requireUuid(root, "correlationId");
        Instant occurredAt = requireInstant(root, "occurredAt");
        UUID userId = optionalUuid(root, "userId");

        JsonNode payload = root.get("payload");
        if (payload == null || !payload.isObject()) {
            throw new NonRetryableAuditPayloadException("Missing audit event payload object");
        }
        String actorType = requireText(payload, "actorType");
        if (!ALLOWED_ACTORS.contains(actorType)) {
            throw new NonRetryableAuditPayloadException("Invalid actorType: " + actorType);
        }
        String action = requireText(payload, "action");
        String resourceType = requireText(payload, "resourceType");
        String resourceId = optionalText(payload, "resourceId");
        String outcome = requireText(payload, "outcome");
        if (!ALLOWED_OUTCOMES.contains(outcome)) {
            throw new NonRetryableAuditPayloadException("Invalid outcome: " + outcome);
        }

        JsonNode metaNode = payload.get("redactedMetadata");
        if (metaNode == null || !metaNode.isObject()) {
            throw new NonRetryableAuditPayloadException("Missing redactedMetadata object");
        }
        Map<String, Object> scrubbed = new LinkedHashMap<>();
        metaNode.properties().forEach(entry -> {
            JsonNode v = entry.getValue();
            if (v.isString()) {
                scrubbed.put(entry.getKey(), v.asString());
            } else if (v.isBoolean()) {
                scrubbed.put(entry.getKey(), v.asBoolean());
            } else if (v.isNumber()) {
                scrubbed.put(entry.getKey(), v.numberValue());
            } else if (v.isNull()) {
                scrubbed.put(entry.getKey(), null);
            } else {
                scrubbed.put(entry.getKey(), SecretRedactor.redact(v.toString()));
            }
        });
        Map<String, Object> finalMetadata = AuditEventOutboxEmitter.scrubMetadata(scrubbed);
        String metadataJson = jsonMapper.writeValueAsString(finalMetadata);

        // Idempotency guard: duplicate RabbitMQ delivery cleanly returns false without duplicate insert
        if (processedEventRepository.existsById(eventId) || auditEventRepository.existsById(eventId)) {
            return false;
        }

        Instant now = clock.instant();
        processedEventRepository.save(new ProcessedEventEntity(eventId, eventType, CONSUMER_NAME, correlationId, now));
        auditEventRepository.save(new AuditEventEntity(
                eventId,
                userId,
                actorType,
                producer,
                action,
                resourceType,
                resourceId,
                outcome,
                correlationId,
                metadataJson,
                occurredAt,
                now));
        return true;
    }

    private static UUID requireUuid(JsonNode node, String field) {
        String text = requireText(node, field);
        try {
            return UUID.fromString(text);
        } catch (IllegalArgumentException ex) {
            throw new NonRetryableAuditPayloadException("Invalid UUID in field " + field, ex);
        }
    }

    private static UUID optionalUuid(JsonNode node, String field) {
        JsonNode child = node.get(field);
        if (child == null || child.isNull() || child.asString("").isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(child.asString().trim());
        } catch (IllegalArgumentException ex) {
            throw new NonRetryableAuditPayloadException("Invalid UUID in optional field " + field, ex);
        }
    }

    private static Instant requireInstant(JsonNode node, String field) {
        String text = requireText(node, field);
        try {
            return Instant.parse(text);
        } catch (Exception ex) {
            throw new NonRetryableAuditPayloadException("Invalid ISO-8601 timestamp in field " + field, ex);
        }
    }

    private static String requireText(JsonNode node, String field) {
        JsonNode child = node.get(field);
        if (child == null || child.isNull() || child.asString("").isBlank()) {
            throw new NonRetryableAuditPayloadException("Missing required field: " + field);
        }
        return child.asString().trim();
    }

    private static String optionalText(JsonNode node, String field) {
        JsonNode child = node.get(field);
        if (child == null || child.isNull()) {
            return null;
        }
        return child.asString();
    }

    public static class NonRetryableAuditPayloadException extends RuntimeException {
        public NonRetryableAuditPayloadException(String message) {
            super(message);
        }

        public NonRetryableAuditPayloadException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
