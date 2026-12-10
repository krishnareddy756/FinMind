package com.finmind.portfolio.config;

import com.finmind.common.messaging.FinMindMessagingSupport;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

@Configuration
public class RabbitFoundationConfig {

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
    public MessageConverter jackson3MessageConverter(JsonMapper jsonMapper) {
        return FinMindMessagingSupport.jackson3MessageConverter(jsonMapper);
    }
}
