package com.finmind.identity;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.assertj.core.api.Assertions.assertThat;

import com.finmind.common.messaging.MessagingConstants;
import com.finmind.common.web.CorrelationIdFilter;
import com.finmind.identity.repository.AuthIdentityRepository;
import com.finmind.identity.repository.DataRightsRequestRepository;
import com.finmind.identity.repository.DataRightsServiceTaskRepository;
import com.finmind.identity.repository.IdentityOutboxEventRepository;
import com.finmind.identity.repository.RefreshSessionRepository;
import com.finmind.identity.repository.UserProfileRepository;
import com.finmind.identity.repository.UserRepository;
import com.finmind.identity.repository.VerificationTokenRepository;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.autoconfigure.exclude=org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration,org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration,org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration,org.springframework.boot.data.redis.autoconfigure.DataRedisAutoConfiguration",
        "spring.data.jpa.repositories.enabled=false",
        "finmind.outbox.relay-enabled=false",
        "HEALTH_RABBIT_ENABLED=false",
        "HEALTH_REDIS_ENABLED=false",
        "spring.rabbitmq.listener.simple.auto-startup=false"
})
@AutoConfigureMockMvc
class IdentityServiceFoundationTest {

    @MockitoBean
    private UserRepository userRepository;

    @MockitoBean
    private UserProfileRepository userProfileRepository;

    @MockitoBean
    private AuthIdentityRepository authIdentityRepository;

    @MockitoBean
    private RefreshSessionRepository refreshSessionRepository;

    @MockitoBean
    private VerificationTokenRepository verificationTokenRepository;

    @MockitoBean
    private DataRightsRequestRepository dataRightsRequestRepository;

    @MockitoBean
    private DataRightsServiceTaskRepository dataRightsServiceTaskRepository;

    @MockitoBean
    private IdentityOutboxEventRepository identityOutboxEventRepository;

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
        var classes = new ClassFileImporter().importPackages("com.finmind.identity");
        noClasses()
                .should().dependOnClassesThat().resideInAnyPackage(
                        "com.finmind.consent..",
                        "com.finmind.expense..",
                        "com.finmind.analytics..",
                        "com.finmind.portfolio..",
                        "com.finmind.news..",
                        "com.finmind.aicfo..",
                        "com.finmind.gateway..",
                        "com.fasterxml.jackson.databind..")
                .check(classes);
    }
}
