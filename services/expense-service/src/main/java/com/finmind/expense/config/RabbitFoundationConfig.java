package com.finmind.expense.config;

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
 * Approved RabbitMQ topology for expense-service (rabbitmq-event-catalog.md).
 * Publishes expense.transactions.changed.v1 and audit.event.v1 via finmind.events,
 * and consumes gated IAM-06 data-rights requests on q.expense.datarights.
 */
@Configuration
public class RabbitFoundationConfig {

    public static final String EXPENSE_DATARIGHTS_QUEUE = "q.expense.datarights";
    public static final String EXPENSE_DATARIGHTS_DLQ = "dlq.expense.datarights";

    public static final String RK_EXPENSE_TRANSACTIONS_CHANGED_V1 = "expense.transactions.changed.v1";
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
    public Queue expenseDataRightsQueue() {
        return QueueBuilder.durable(EXPENSE_DATARIGHTS_QUEUE)
                .withArgument("x-dead-letter-exchange", MessagingConstants.DLX_EXCHANGE)
                .withArgument("x-dead-letter-routing-key", EXPENSE_DATARIGHTS_DLQ)
                .build();
    }

    @Bean
    public Queue expenseDataRightsDlq() {
        return QueueBuilder.durable(EXPENSE_DATARIGHTS_DLQ).build();
    }

    @Bean
    public Binding expenseDataRightsExportBinding(Queue expenseDataRightsQueue, TopicExchange finmindEventsExchange) {
        return BindingBuilder.bind(expenseDataRightsQueue)
                .to(finmindEventsExchange)
                .with(RK_EXPORT_REQUESTED_V1);
    }

    @Bean
    public Binding expenseDataRightsDeletionBinding(Queue expenseDataRightsQueue, TopicExchange finmindEventsExchange) {
        return BindingBuilder.bind(expenseDataRightsQueue)
                .to(finmindEventsExchange)
                .with(RK_DELETION_REQUESTED_V1);
    }

    @Bean
    public Binding expenseDataRightsDlqBinding(Queue expenseDataRightsDlq, DirectExchange finmindDlxExchange) {
        return BindingBuilder.bind(expenseDataRightsDlq)
                .to(finmindDlxExchange)
                .with(EXPENSE_DATARIGHTS_DLQ);
    }

    @Bean
    public MessageConverter jackson3MessageConverter(JsonMapper jsonMapper) {
        return FinMindMessagingSupport.jackson3MessageConverter(jsonMapper);
    }
}
