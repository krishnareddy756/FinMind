package com.finmind.expense;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.finmind.common.messaging.MessagingConstants;
import com.finmind.common.web.CorrelationIdFilter;
import com.finmind.expense.repository.BudgetRepository;
import com.finmind.expense.repository.CategoryRepository;
import com.finmind.expense.repository.DuplicateMatchRuleRepository;
import com.finmind.expense.repository.ImportBatchRepository;
import com.finmind.expense.repository.ImportStagedRowRepository;
import com.finmind.expense.repository.ImportValidationErrorRepository;
import com.finmind.expense.repository.OutboxEventRepository;
import com.finmind.expense.repository.ProcessedEventRepository;
import com.finmind.expense.repository.TransactionRepository;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.support.converter.JacksonJsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = {
        "spring.autoconfigure.exclude=org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration,org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration,org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration",
        "spring.data.jpa.repositories.enabled=false",
        "finmind.outbox.relay-enabled=false",
        "HEALTH_RABBIT_ENABLED=false",
        "HEALTH_REDIS_ENABLED=false",
        "spring.rabbitmq.listener.simple.auto-startup=false"
})
@AutoConfigureMockMvc
class ExpenseServiceFoundationTest {

    @MockitoBean
    private CategoryRepository categoryRepository;

    @MockitoBean
    private BudgetRepository budgetRepository;

    @MockitoBean
    private TransactionRepository transactionRepository;

    @MockitoBean
    private ImportBatchRepository importBatchRepository;

    @MockitoBean
    private ImportStagedRowRepository importStagedRowRepository;

    @MockitoBean
    private ImportValidationErrorRepository importValidationErrorRepository;

    @MockitoBean
    private DuplicateMatchRuleRepository duplicateMatchRuleRepository;

    @MockitoBean
    private OutboxEventRepository outboxEventRepository;

    @MockitoBean
    private ProcessedEventRepository processedEventRepository;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private TopicExchange finmindEventsExchange;

    @Autowired
    private MessageConverter jackson3MessageConverter;

    @Test
    void livenessProbeRespondsUpWithCorrelationId() throws Exception {
        UUID corrId = UUID.randomUUID();
        mockMvc.perform(get("/actuator/health/liveness")
                        .header(CorrelationIdFilter.HEADER_NAME, corrId.toString()))
                .andExpect(status().isOk())
                .andExpect(header().string(CorrelationIdFilter.HEADER_NAME, corrId.toString()))
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void unauthenticatedTransactionsRouteReturnsRfc9457Unauthorized() throws Exception {
        UUID corrId = UUID.randomUUID();
        mockMvc.perform(get("/api/v1/transactions")
                        .header(CorrelationIdFilter.HEADER_NAME, corrId.toString()))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(CorrelationIdFilter.HEADER_NAME, corrId.toString()))
                .andExpect(jsonPath("$.errorCode").value("UNAUTHORIZED"))
                .andExpect(jsonPath("$.correlationId").value(corrId.toString()))
                .andExpect(jsonPath("$.status").value(401));
    }

    @Test
    void unknownRouteReturnsStandardRfc9457NotFoundEnvelope() throws Exception {
        UUID corrId = UUID.randomUUID();
        mockMvc.perform(get("/api/v1/does-not-exist-m1")
                        .header(CorrelationIdFilter.HEADER_NAME, corrId.toString()))
                .andExpect(status().isNotFound())
                .andExpect(header().string(CorrelationIdFilter.HEADER_NAME, corrId.toString()))
                .andExpect(jsonPath("$.errorCode").value("RESOURCE_NOT_FOUND"))
                .andExpect(jsonPath("$.correlationId").value(corrId.toString()))
                .andExpect(jsonPath("$.status").value(404));
    }

    @Test
    void rabbitMqFoundationBeansAreConfiguredWithJackson3() {
        assertThat(finmindEventsExchange.getName()).isEqualTo(MessagingConstants.EVENTS_EXCHANGE);
        assertThat(jackson3MessageConverter).isInstanceOf(JacksonJsonMessageConverter.class);
    }

    @Test
    void architectureEnforcesZeroCrossServiceRedisAwsAndJackson2Isolation() {
        var classes = new ClassFileImporter().importPackages("com.finmind.expense");
        noClasses()
                .should().dependOnClassesThat().resideInAnyPackage(
                        "com.finmind.identity..",
                        "com.finmind.consent..",
                        "com.finmind.analytics..",
                        "com.finmind.portfolio..",
                        "com.finmind.news..",
                        "com.finmind.aicfo..",
                        "com.finmind.gateway..",
                        "software.amazon.awssdk..",
                        "com.fasterxml.jackson.databind..")
                .check(classes);
        noClasses()
                .should().dependOnClassesThat().resideInAnyPackage("org.springframework.data.redis..")
                .check(classes);
    }
}
