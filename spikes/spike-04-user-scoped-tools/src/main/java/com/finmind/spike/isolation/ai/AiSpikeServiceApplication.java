package com.finmind.spike.isolation.ai;

import com.finmind.spike.isolation.shared.SpikeSignedTokenService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.web.client.RestClient;

/**
 * Isolated microservice #2 (ai-spike-svc).
 * Explicitly excludes DataSource & JPA auto-configuration to prove DEC-05
 * (no direct database access to expense-service tables; strictly REST via DEC-03).
 */
@SpringBootApplication(
        scanBasePackages = "com.finmind.spike.isolation.ai",
        exclude = {DataSourceAutoConfiguration.class, HibernateJpaAutoConfiguration.class}
)
public class AiSpikeServiceApplication {

    @Bean
    RestClient expenseRestClient(@Value("${spike.expense-service.base-url}") String baseUrl) {
        return RestClient.builder().baseUrl(baseUrl).build();
    }

    @Bean
    SpikeSignedTokenService aiTokenService(
            @Value("${spike.auth.signing-secret:spike-m0-local-test-secret-only}") String secret) {
        return new SpikeSignedTokenService(secret);
    }
}
