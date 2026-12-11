package com.finmind.gateway;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.finmind.common.security.HeaderSecurityConstants;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.web.reactive.server.WebTestClient;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "HEALTH_REDIS_ENABLED=false",
            "finmind.gateway.security.revocation-check-enabled=false",
            "finmind.gateway.security.rate-limit-enabled=false"
        })
class ApiGatewayFoundationTest {

    @LocalServerPort
    private int port;

    private WebTestClient webTestClient;

    @BeforeEach
    void setUp() {
        this.webTestClient =
                WebTestClient.bindToServer().baseUrl("http://localhost:" + port).build();
    }

    @Test
    void livenessProbeRespondsUpWithCorrelationId() {
        webTestClient.get()
                .uri("/actuator/health/liveness")
                .exchange()
                .expectStatus().isOk()
                .expectHeader().exists(HeaderSecurityConstants.CORRELATION_ID_HEADER)
                .expectBody()
                .jsonPath("$.status").isEqualTo("UP");
    }

    @Test
    void internalRoutesAreBlockedAtEdgeWithRfc9457Forbidden() {
        UUID corrId = UUID.randomUUID();
        webTestClient.get()
                .uri("/internal/v1/expenses/period-summary")
                .header(HeaderSecurityConstants.CORRELATION_ID_HEADER, corrId.toString())
                .exchange()
                .expectStatus().isForbidden()
                .expectHeader().valueEquals(HeaderSecurityConstants.CORRELATION_ID_HEADER, corrId.toString())
                .expectBody()
                .jsonPath("$.errorCode").isEqualTo("INTERNAL_ROUTE_FORBIDDEN")
                .jsonPath("$.status").isEqualTo(403)
                .jsonPath("$.correlationId").isEqualTo(corrId.toString());
    }

    @Test
    void gatewayHasZeroPersistenceOrDomainServiceDependencies() {
        var classes = new ClassFileImporter().importPackages("com.finmind.gateway");
        noClasses()
                .should().dependOnClassesThat().resideInAnyPackage(
                        "jakarta.persistence..",
                        "org.springframework.data.jpa..",
                        "com.finmind.identity..",
                        "com.finmind.consent..",
                        "com.finmind.expense..",
                        "com.finmind.analytics..",
                        "com.finmind.portfolio..",
                        "com.finmind.news..",
                        "com.finmind.aicfo..")
                .check(classes);
    }
}
