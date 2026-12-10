package com.finmind.common.messaging;

import java.util.Set;
import org.slf4j.MDC;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.support.converter.JacksonJsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reusable RabbitMQ messaging infrastructure utilities: Jackson 3 converter, exchange factories,
 * AMQP correlation/causation propagation, and secret-key payload guard (A-SEC-10, A-OBS-05).
 */
public final class FinMindMessagingSupport {

    private static final Set<String> FORBIDDEN_PAYLOAD_KEYS = Set.of(
            "password", "passwordhash", "accesstoken", "access_token",
            "refreshtoken", "refresh_token", "apikey", "api_key",
            "gemini_api_key", "clientsecret", "client_secret", "dek", "encrypteddek");

    private FinMindMessagingSupport() {}

    public static MessageConverter jackson3MessageConverter(JsonMapper jsonMapper) {
        return new JacksonJsonMessageConverter(jsonMapper);
    }

    public static TopicExchange eventsExchange() {
        return new TopicExchange(MessagingConstants.EVENTS_EXCHANGE, true, false);
    }

    public static DirectExchange retryExchange() {
        return new DirectExchange(MessagingConstants.RETRY_EXCHANGE, true, false);
    }

    public static DirectExchange dlxExchange() {
        return new DirectExchange(MessagingConstants.DLX_EXCHANGE, true, false);
    }

    public static void populateHeaders(MessageProperties props, EventEnvelope<?> envelope) {
        props.setMessageId(envelope.eventId().toString());
        props.setCorrelationId(envelope.correlationId().toString());
        props.setHeader(MessagingConstants.HEADER_CORRELATION_ID, envelope.correlationId().toString());
        if (envelope.causationId() != null) {
            props.setHeader(MessagingConstants.HEADER_CAUSATION_ID, envelope.causationId().toString());
        }
        if (envelope.traceparent() != null) {
            props.setHeader(MessagingConstants.HEADER_TRACEPARENT, envelope.traceparent());
        }
        props.setHeader(MessagingConstants.HEADER_EVENT_TYPE, envelope.eventType());
        props.setHeader(MessagingConstants.HEADER_SCHEMA_VERSION, envelope.schemaVersion());
        props.setHeader(MessagingConstants.HEADER_RETRY_COUNT, 0);
    }

    public static void restoreMdc(Message message) {
        if (message == null || message.getMessageProperties() == null) {
            return;
        }
        Object corr = message.getMessageProperties().getHeader(MessagingConstants.HEADER_CORRELATION_ID);
        if (corr != null) {
            MDC.put("correlationId", corr.toString());
        }
        Object causation = message.getMessageProperties().getHeader(MessagingConstants.HEADER_CAUSATION_ID);
        if (causation != null) {
            MDC.put("causationId", causation.toString());
        }
    }

    public static void clearMdc() {
        MDC.remove("correlationId");
        MDC.remove("causationId");
    }

    public static void assertNoForbiddenSecretFields(String serializedJson) {
        if (serializedJson == null) {
            return;
        }
        String lower = serializedJson.toLowerCase();
        for (String key : FORBIDDEN_PAYLOAD_KEYS) {
            if (lower.contains("\"" + key + "\"")) {
                throw new IllegalArgumentException(
                        "Event payload violates A-SEC-10 by containing forbidden secret field: " + key);
            }
        }
    }
}
