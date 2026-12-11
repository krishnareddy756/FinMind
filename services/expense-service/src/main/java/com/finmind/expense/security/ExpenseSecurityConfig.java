package com.finmind.expense.security;

import com.finmind.common.web.ApiProblemDetail;
import com.finmind.common.web.CorrelationIdFilter;
import com.finmind.expense.config.ExpensePolicyProperties;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.web.SecurityFilterChain;
import tools.jackson.databind.json.JsonMapper;

/**
 * Zero-trust RS256 Resource Server for expense-service (ADR-007, BR-01).
 * Independently validates JWT signature via JWKS, issuer, audience, and expiration.
 * User identity is derived strictly from JWT subject (sub); client identity headers are never trusted.
 */
@Configuration
public class ExpenseSecurityConfig {

    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @Bean
    @ConditionalOnMissingBean(JwtDecoder.class)
    public JwtDecoder expenseJwtDecoder(ExpensePolicyProperties properties) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(properties.getAuth().getJwksUri())
                .jwsAlgorithm(SignatureAlgorithm.RS256)
                .build();
        decoder.setJwtValidator(buildValidators(properties));
        return decoder;
    }

    public static OAuth2TokenValidator<Jwt> buildValidators(ExpensePolicyProperties properties) {
        OAuth2TokenValidator<Jwt> withIssuer =
                JwtValidators.createDefaultWithIssuer(properties.getAuth().getIssuer());
        OAuth2TokenValidator<Jwt> audienceValidator = jwt -> {
            List<String> aud = jwt.getAudience();
            if (aud != null && aud.contains(properties.getAuth().getAudience())) {
                return OAuth2TokenValidatorResult.success();
            }
            return OAuth2TokenValidatorResult.failure(
                    new OAuth2Error("invalid_token", "JWT audience claim mismatch", null));
        };
        return new DelegatingOAuth2TokenValidator<>(withIssuer, audienceValidator);
    }

    @Bean
    public SecurityFilterChain expenseSecurityFilterChain(HttpSecurity http, JwtDecoder expenseJwtDecoder)
            throws Exception {
        return http.csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth.dispatcherTypeMatchers(DispatcherType.ERROR)
                        .permitAll()
                        .requestMatchers("/actuator/health/**", "/actuator/info")
                        .permitAll()
                        .requestMatchers(
                                "/api/v1/transactions/**",
                                "/api/v1/categories/**",
                                "/api/v1/imports/**",
                                "/api/v1/budgets/**",
                                "/api/v1/expenses/**",
                                "/internal/v1/**")
                        .authenticated()
                        .anyRequest()
                        .permitAll())
                .oauth2ResourceServer(oauth2 -> oauth2.jwt(jwt -> jwt.decoder(expenseJwtDecoder))
                        .authenticationEntryPoint((request, response, authException) -> writeProblem(
                                request,
                                response,
                                HttpStatus.UNAUTHORIZED,
                                "UNAUTHORIZED",
                                "Valid bearer access token is required.")))
                .exceptionHandling(ex -> ex.accessDeniedHandler((request, response, accessDeniedException) ->
                        writeProblem(
                                request,
                                response,
                                HttpStatus.FORBIDDEN,
                                "FORBIDDEN",
                                "You do not have permission to perform this action.")))
                .build();
    }

    private void writeProblem(
            HttpServletRequest request,
            HttpServletResponse response,
            HttpStatus status,
            String errorCode,
            String detail)
            throws IOException {
        String corrHeader = MDC.get(CorrelationIdFilter.MDC_KEY);
        if (corrHeader == null) {
            corrHeader = request.getHeader(CorrelationIdFilter.HEADER_NAME);
        }
        UUID corrUuid = parseUuidOrRandom(corrHeader);
        ApiProblemDetail problem = ApiProblemDetail.of(
                status.value(),
                errorCode,
                status.getReasonPhrase(),
                detail,
                request.getRequestURI(),
                corrUuid,
                false,
                null,
                List.of(),
                List.of());
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setHeader(CorrelationIdFilter.HEADER_NAME, corrUuid.toString());
        response.getWriter().write(jsonMapper.writeValueAsString(problem));
    }

    private static UUID parseUuidOrRandom(String raw) {
        if (raw != null && !raw.isBlank()) {
            try {
                return UUID.fromString(raw.trim());
            } catch (IllegalArgumentException ignored) {
                // fall through
            }
        }
        return UUID.randomUUID();
    }
}
