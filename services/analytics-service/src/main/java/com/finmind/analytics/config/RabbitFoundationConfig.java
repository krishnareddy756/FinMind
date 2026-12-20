package com.finmind.analytics.config;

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
 * Approved RabbitMQ topology for analytics-service (rabbitmq-event-catalog.md).
 * Consumes expense.transactions.changed.v1 on q.analytics.expense-changed with 3-tier TTL retry (5s/30s/120s),
 * consent.revoked.v1 on q.analytics.consent-revoked, and gated IAM-06 data-rights events on q.analytics.datarights.
 */
@Configuration
public class RabbitFoundationConfig {

    public static final String QUEUE_EXPENSE_CHANGED = "q.analytics.expense-changed";
    public static final String DLQ_EXPENSE_CHANGED = "dlq.analytics.expense-changed";
    public static final String RETRY_EXPENSE_CHANGED_5S = "q.analytics.expense-changed.retry.5s";
    public static final String RETRY_EXPENSE_CHANGED_30S = "q.analytics.expense-changed.retry.30s";
    public static final String RETRY_EXPENSE_CHANGED_120S = "q.analytics.expense-changed.retry.120s";

    public static final String QUEUE_CONSENT_REVOKED = "q.analytics.consent-revoked";
    public static final String DLQ_CONSENT_REVOKED = "dlq.analytics.consent-revoked";

    public static final String QUEUE_DATARIGHTS = "q.analytics.datarights";
    public static final String DLQ_DATARIGHTS = "dlq.analytics.datarights";

    public static final String RK_EXPENSE_TRANSACTIONS_CHANGED_V1 = "expense.transactions.changed.v1";
    public static final String RK_CONSENT_REVOKED_V1 = "consent.revoked.v1";
    public static final String RK_AUDIT_EVENT_V1 = "audit.event.v1";
    public static final String RK_EXPORT_REQUESTED_V1 = "identity.user.export-requested.v1";
    public static final String RK_DELETION_REQUESTED_V1 = "identity.user.deletion-requested.v1";
    public static final String SCHEMA_VERSION_V1 = "v1";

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
    public Queue analyticsExpenseChangedQueue() {
        return QueueBuilder.durable(QUEUE_EXPENSE_CHANGED)
                .deadLetterExchange(MessagingConstants.DLX_EXCHANGE)
                .deadLetterRoutingKey(DLQ_EXPENSE_CHANGED)
                .build();
    }

    @Bean
    public Queue analyticsExpenseChangedDlq() {
        return QueueBuilder.durable(DLQ_EXPENSE_CHANGED).build();
    }

    @Bean
    public Queue analyticsExpenseChangedRetry5s() {
        return retryQueue(RETRY_EXPENSE_CHANGED_5S, 5_000L, RK_EXPENSE_TRANSACTIONS_CHANGED_V1);
    }

    @Bean
    public Queue analyticsExpenseChangedRetry30s() {
        return retryQueue(RETRY_EXPENSE_CHANGED_30S, 30_000L, RK_EXPENSE_TRANSACTIONS_CHANGED_V1);
    }

    @Bean
    public Queue analyticsExpenseChangedRetry120s() {
        return retryQueue(RETRY_EXPENSE_CHANGED_120S, 120_000L, RK_EXPENSE_TRANSACTIONS_CHANGED_V1);
    }

    @Bean
    public Queue analyticsConsentRevokedQueue() {
        return QueueBuilder.durable(QUEUE_CONSENT_REVOKED)
                .deadLetterExchange(MessagingConstants.DLX_EXCHANGE)
                .deadLetterRoutingKey(DLQ_CONSENT_REVOKED)
                .build();
    }

    @Bean
    public Queue analyticsConsentRevokedDlq() {
        return QueueBuilder.durable(DLQ_CONSENT_REVOKED).build();
    }

    @Bean
    public Queue analyticsDataRightsQueue() {
        return QueueBuilder.durable(QUEUE_DATARIGHTS)
                .deadLetterExchange(MessagingConstants.DLX_EXCHANGE)
                .deadLetterRoutingKey(DLQ_DATARIGHTS)
                .build();
    }

    @Bean
    public Queue analyticsDataRightsDlq() {
        return QueueBuilder.durable(DLQ_DATARIGHTS).build();
    }

    @Bean
    public Binding bindExpenseChanged(Queue analyticsExpenseChangedQueue, TopicExchange finmindEventsExchange) {
        return BindingBuilder.bind(analyticsExpenseChangedQueue)
                .to(finmindEventsExchange)
                .with(RK_EXPENSE_TRANSACTIONS_CHANGED_V1);
    }

    @Bean
    public Binding bindExpenseChangedDlq(Queue analyticsExpenseChangedDlq, DirectExchange finmindDlxExchange) {
        return BindingBuilder.bind(analyticsExpenseChangedDlq)
                .to(finmindDlxExchange)
                .with(DLQ_EXPENSE_CHANGED);
    }

    @Bean
    public Binding bindExpenseChangedRetry5s(
            Queue analyticsExpenseChangedRetry5s, DirectExchange finmindRetryExchange) {
        return BindingBuilder.bind(analyticsExpenseChangedRetry5s)
                .to(finmindRetryExchange)
                .with(RETRY_EXPENSE_CHANGED_5S);
    }

    @Bean
    public Binding bindExpenseChangedRetry30s(
            Queue analyticsExpenseChangedRetry30s, DirectExchange finmindRetryExchange) {
        return BindingBuilder.bind(analyticsExpenseChangedRetry30s)
                .to(finmindRetryExchange)
                .with(RETRY_EXPENSE_CHANGED_30S);
    }

    @Bean
    public Binding bindExpenseChangedRetry120s(
            Queue analyticsExpenseChangedRetry120s, DirectExchange finmindRetryExchange) {
        return BindingBuilder.bind(analyticsExpenseChangedRetry120s)
                .to(finmindRetryExchange)
                .with(RETRY_EXPENSE_CHANGED_120S);
    }

    @Bean
    public Binding bindConsentRevoked(Queue analyticsConsentRevokedQueue, TopicExchange finmindEventsExchange) {
        return BindingBuilder.bind(analyticsConsentRevokedQueue)
                .to(finmindEventsExchange)
                .with(RK_CONSENT_REVOKED_V1);
    }

    @Bean
    public Binding bindConsentRevokedDlq(Queue analyticsConsentRevokedDlq, DirectExchange finmindDlxExchange) {
        return BindingBuilder.bind(analyticsConsentRevokedDlq)
                .to(finmindDlxExchange)
                .with(DLQ_CONSENT_REVOKED);
    }

    @Bean
    public Binding bindDataRightsExport(Queue analyticsDataRightsQueue, TopicExchange finmindEventsExchange) {
        return BindingBuilder.bind(analyticsDataRightsQueue)
                .to(finmindEventsExchange)
                .with(RK_EXPORT_REQUESTED_V1);
    }

    @Bean
    public Binding bindDataRightsDeletion(Queue analyticsDataRightsQueue, TopicExchange finmindEventsExchange) {
        return BindingBuilder.bind(analyticsDataRightsQueue)
                .to(finmindEventsExchange)
                .with(RK_DELETION_REQUESTED_V1);
    }

    @Bean
    public Binding bindDataRightsDlq(Queue analyticsDataRightsDlq, DirectExchange finmindDlxExchange) {
        return BindingBuilder.bind(analyticsDataRightsDlq)
                .to(finmindDlxExchange)
                .with(DLQ_DATARIGHTS);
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
