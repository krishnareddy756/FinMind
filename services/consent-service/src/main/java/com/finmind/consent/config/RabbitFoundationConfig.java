package com.finmind.consent.config;

import com.finmind.common.messaging.FinMindMessagingSupport;
import com.finmind.common.messaging.MessagingConstants;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

/**
 * Durable RabbitMQ topology for consent-service matching docs/api-contracts/rabbitmq-event-catalog.md (ADR-004, ADR-008).
 */
@Configuration
public class RabbitFoundationConfig {

    public static final String QUEUE_AUDIT_EVENTS = "q.consent.audit-events";
    public static final String DLQ_AUDIT_EVENTS = "dlq.consent.audit-events";
    public static final String RETRY_AUDIT_5S = "q.consent.audit-events.retry.5s";
    public static final String RETRY_AUDIT_30S = "q.consent.audit-events.retry.30s";
    public static final String RETRY_AUDIT_120S = "q.consent.audit-events.retry.120s";

    public static final String QUEUE_DATARIGHTS = "q.consent.datarights";
    public static final String DLQ_DATARIGHTS = "dlq.consent.datarights";

    public static final String RK_AUDIT_EVENT_V1 = "audit.event.v1";
    public static final String RK_EXPORT_REQUESTED_V1 = "identity.user.export-requested.v1";
    public static final String RK_DELETION_REQUESTED_V1 = "identity.user.deletion-requested.v1";

    @Bean
    public TopicExchange finmindEventsExchange() {
        return FinMindMessagingSupport.eventsExchange();
    }

    @Bean
    public DirectExchange finmindRetryExchange() {
        return FinMindMessagingSupport.retryExchange();
    }

    @Bean
    public DirectExchange finmindDlxExchange() {
        return FinMindMessagingSupport.dlxExchange();
    }

    @Bean
    public Queue consentAuditQueue() {
        return QueueBuilder.durable(QUEUE_AUDIT_EVENTS)
                .deadLetterExchange(MessagingConstants.DLX_EXCHANGE)
                .deadLetterRoutingKey(DLQ_AUDIT_EVENTS)
                .build();
    }

    @Bean
    public Queue consentAuditDlq() {
        return QueueBuilder.durable(DLQ_AUDIT_EVENTS).build();
    }

    @Bean
    public Queue consentAuditRetry5s() {
        return retryQueue(RETRY_AUDIT_5S, 5_000L, RK_AUDIT_EVENT_V1);
    }

    @Bean
    public Queue consentAuditRetry30s() {
        return retryQueue(RETRY_AUDIT_30S, 30_000L, RK_AUDIT_EVENT_V1);
    }

    @Bean
    public Queue consentAuditRetry120s() {
        return retryQueue(RETRY_AUDIT_120S, 120_000L, RK_AUDIT_EVENT_V1);
    }

    @Bean
    public Queue consentDataRightsQueue() {
        return QueueBuilder.durable(QUEUE_DATARIGHTS)
                .deadLetterExchange(MessagingConstants.DLX_EXCHANGE)
                .deadLetterRoutingKey(DLQ_DATARIGHTS)
                .build();
    }

    @Bean
    public Queue consentDataRightsDlq() {
        return QueueBuilder.durable(DLQ_DATARIGHTS).build();
    }

    @Bean
    public Binding bindAuditEvents(Queue consentAuditQueue, TopicExchange finmindEventsExchange) {
        return BindingBuilder.bind(consentAuditQueue).to(finmindEventsExchange).with(RK_AUDIT_EVENT_V1);
    }

    @Bean
    public Binding bindAuditDlq(Queue consentAuditDlq, DirectExchange finmindDlxExchange) {
        return BindingBuilder.bind(consentAuditDlq).to(finmindDlxExchange).with(DLQ_AUDIT_EVENTS);
    }

    @Bean
    public Binding bindAuditRetry5s(Queue consentAuditRetry5s, DirectExchange finmindRetryExchange) {
        return BindingBuilder.bind(consentAuditRetry5s).to(finmindRetryExchange).with(RETRY_AUDIT_5S);
    }

    @Bean
    public Binding bindAuditRetry30s(Queue consentAuditRetry30s, DirectExchange finmindRetryExchange) {
        return BindingBuilder.bind(consentAuditRetry30s).to(finmindRetryExchange).with(RETRY_AUDIT_30S);
    }

    @Bean
    public Binding bindAuditRetry120s(Queue consentAuditRetry120s, DirectExchange finmindRetryExchange) {
        return BindingBuilder.bind(consentAuditRetry120s).to(finmindRetryExchange).with(RETRY_AUDIT_120S);
    }

    @Bean
    public Binding bindDataRightsExport(Queue consentDataRightsQueue, TopicExchange finmindEventsExchange) {
        return BindingBuilder.bind(consentDataRightsQueue).to(finmindEventsExchange).with(RK_EXPORT_REQUESTED_V1);
    }

    @Bean
    public Binding bindDataRightsDeletion(Queue consentDataRightsQueue, TopicExchange finmindEventsExchange) {
        return BindingBuilder.bind(consentDataRightsQueue).to(finmindEventsExchange).with(RK_DELETION_REQUESTED_V1);
    }

    @Bean
    public Binding bindDataRightsDlq(Queue consentDataRightsDlq, DirectExchange finmindDlxExchange) {
        return BindingBuilder.bind(consentDataRightsDlq).to(finmindDlxExchange).with(DLQ_DATARIGHTS);
    }

    @Bean
    public MessageConverter jackson3MessageConverter(JsonMapper jsonMapper) {
        return FinMindMessagingSupport.jackson3MessageConverter(jsonMapper);
    }

    private static Queue retryQueue(String name, long ttlMs, String targetRoutingKey) {
        return QueueBuilder.durable(name)
                .ttl((int) ttlMs)
                .deadLetterExchange(MessagingConstants.EVENTS_EXCHANGE)
                .deadLetterRoutingKey(targetRoutingKey)
                .build();
    }
}
