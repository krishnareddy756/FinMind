package com.finmind.analytics;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.finmind.analytics.repository.CalculationRunRepository;
import com.finmind.analytics.repository.DashboardProjectionRepository;
import com.finmind.analytics.repository.FxRateSnapshotRepository;
import com.finmind.analytics.repository.NetWorthComponentRepository;
import com.finmind.analytics.repository.NetWorthSnapshotRepository;
import com.finmind.analytics.repository.OutboxEventRepository;
import com.finmind.analytics.repository.PeriodFinancialSummaryRepository;
import com.finmind.analytics.repository.ProcessedEventRepository;
import com.finmind.common.messaging.MessagingConstants;
import com.finmind.common.web.CorrelationIdFilter;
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
        "spring.autoconfigure.exclude=org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration,org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration,org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration,org.springframework.boot.data.redis.autoconfigure.DataRedisAutoConfiguration",
        "spring.data.jpa.repositories.enabled=false",
        "finmind.outbox.relay-enabled=false",
        "HEALTH_RABBIT_ENABLED=false",
        "HEALTH_REDIS_ENABLED=false",
        "spring.rabbitmq.listener.simple.auto-startup=false"
})
@AutoConfigureMockMvc
class AnalyticsServiceFoundationTest {

    @MockitoBean
    private OutboxEventRepository outboxEventRepository;

    @MockitoBean
    private ProcessedEventRepository processedEventRepository;

    @MockitoBean
    private FxRateSnapshotRepository fxRateSnapshotRepository;

    @MockitoBean
    private DashboardProjectionRepository dashboardProjectionRepository;

    @MockitoBean
    private PeriodFinancialSummaryRepository periodFinancialSummaryRepository;

    @MockitoBean
    private NetWorthSnapshotRepository netWorthSnapshotRepository;

    @MockitoBean
    private NetWorthComponentRepository netWorthComponentRepository;

    @MockitoBean
    private CalculationRunRepository calculationRunRepository;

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
    void unauthenticatedDashboardRouteReturnsRfc9457Unauthorized() throws Exception {
        UUID corrId = UUID.randomUUID();
        mockMvc.perform(get("/api/v1/dashboard/overview")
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
    void architectureEnforcesZeroCrossServiceAndJackson2DatabindIsolation() {
        var classes = new ClassFileImporter().importPackages("com.finmind.analytics");
        noClasses()
                .should()
                .dependOnClassesThat()
                .resideInAnyPackage(
                        "com.finmind.identity..",
                        "com.finmind.consent..",
                        "com.finmind.expense..",
                        "com.finmind.portfolio..",
                        "com.finmind.news..",
                        "com.finmind.aicfo..",
                        "com.finmind.gateway..",
                        "com.fasterxml.jackson.databind..")
                .check(classes);
    }
}
