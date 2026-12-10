package com.finmind.common.messaging;

/**
 * Shared RabbitMQ exchange names, AMQP headers, and retry policies (rabbitmq-event-catalog.md, PF-05).
 */
public final class MessagingConstants {

    private MessagingConstants() {}

    public static final String EVENTS_EXCHANGE = "finmind.events";
    public static final String RETRY_EXCHANGE = "finmind.retry";
    public static final String DLX_EXCHANGE = "finmind.dlx";

    public static final String HEADER_CORRELATION_ID = "x-correlation-id";
    public static final String HEADER_CAUSATION_ID = "x-causation-id";
    public static final String HEADER_TRACEPARENT = "traceparent";
    public static final String HEADER_SCHEMA_VERSION = "x-schema-version";
    public static final String HEADER_EVENT_TYPE = "x-event-type";
    public static final String HEADER_RETRY_COUNT = "x-retry-count";

    public static final int MAX_RETRIES = 3;
    public static final long[] STANDARD_RETRY_DELAYS_MS = {5_000L, 30_000L, 120_000L};
    public static final long[] DATARIGHTS_RETRY_DELAYS_MS = {10_000L, 60_000L, 300_000L};
}
