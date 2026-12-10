package com.finmind.common.messaging;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Canonical RabbitMQ event envelope matching contracts/events/event-envelope.v1.schema.json (ADR-004, DMD-007).
 */
public record EventEnvelope<T>(
        UUID eventId,
        String eventType,
        String schemaVersion,
        Instant occurredAt,
        String producer,
        String aggregateType,
        UUID aggregateId,
        UUID userId,
        UUID correlationId,
        UUID causationId,
        String traceparent,
        T payload) {

    public static final String SCHEMA_VERSION_V1 = "v1";

    public EventEnvelope {
        Objects.requireNonNull(eventId, "eventId must not be null");
        Objects.requireNonNull(eventType, "eventType must not be null");
        Objects.requireNonNull(schemaVersion, "schemaVersion must not be null");
        Objects.requireNonNull(occurredAt, "occurredAt must not be null");
        Objects.requireNonNull(producer, "producer must not be null");
        Objects.requireNonNull(aggregateType, "aggregateType must not be null");
        Objects.requireNonNull(aggregateId, "aggregateId must not be null");
        Objects.requireNonNull(correlationId, "correlationId must not be null");
        Objects.requireNonNull(payload, "payload must not be null");
    }

    public static <T> EventEnvelope<T> createV1(
            String eventType,
            String producer,
            String aggregateType,
            UUID aggregateId,
            UUID userId,
            UUID correlationId,
            UUID causationId,
            String traceparent,
            T payload) {
        return new EventEnvelope<>(
                UUID.randomUUID(),
                eventType,
                SCHEMA_VERSION_V1,
                Instant.now(),
                producer,
                aggregateType,
                aggregateId,
                userId,
                correlationId,
                causationId,
                traceparent,
                payload);
    }
}
