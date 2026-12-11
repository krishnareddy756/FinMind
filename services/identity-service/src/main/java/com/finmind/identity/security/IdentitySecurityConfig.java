package com.finmind.identity.security;

import com.finmind.common.web.ApiProblemDetail;
import com.finmind.common.web.CorrelationIdFilter;
import com.finmind.identity.config.AuthPolicyProperties;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.proc.JWSVerificationKeySelector;
import com.nimbusds.jose.proc.SecurityContext;
import com.nimbusds.jwt.proc.DefaultJWTProcessor;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import org.slf4j.MDC;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.web.SecurityFilterChain;
import tools.jackson.databind.json.JsonMapper;

/**
 * Spring Security 7.2 stateless RS256 Resource Server for identity-service (ADR-007).
 * Enforces issuer, audience, expiration, and Redis jti revocation while preserving Spike 4
 * DispatcherType.ERROR handling so 400/404 responses are never masked as 401.
 */
@Configuration
public class IdentitySecurityConfig {

    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @Bean
    public JwtDecoder identityJwtDecoder(
            RsaSigningKeyManager keyManager,
            AuthPolicyProperties properties,
            IdentityRedisGuard redisGuard) {
        JWKSource<SecurityContext> dynamicJwkSource =
                (jwkSelector, context) -> jwkSelector.select(keyManager.getPublicJwkSet());

        DefaultJWTProcessor<SecurityContext> jwtProcessor = new DefaultJWTProcessor<>();
        jwtProcessor.setJWSKeySelector(new JWSVerificationKeySelector<>(JWSAlgorithm.RS256, dynamicJwkSource));

        NimbusJwtDecoder decoder = new NimbusJwtDecoder(jwtProcessor);

        OAuth2TokenValidator<Jwt> withIssuer = JwtValidators.createDefaultWithIssuer(properties.getIssuer());
        OAuth2TokenValidator<Jwt> audienceValidator = jwt -> {
            List<String> aud = jwt.getAudience();
            if (aud != null && aud.contains(properties.getAudience())) {
                return OAuth2TokenValidatorResult.success();
            }
            return OAuth2TokenValidatorResult.failure(
                    new OAuth2Error("invalid_token", "JWT audience claim mismatch", null));
        };
        OAuth2TokenValidator<Jwt> revocationValidator = jwt -> {
            if (redisGuard.isAccessTokenRevoked(jwt.getId())) {
                return OAuth2TokenValidatorResult.failure(
                        new OAuth2Error("token_revoked", "Access token has been revoked", null));
            }
            return OAuth2TokenValidatorResult.success();
        };
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(withIssuer, audienceValidator, revocationValidator));
        return decoder;
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http, JwtDecoder identityJwtDecoder) throws Exception {
        return http.csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth.dispatcherTypeMatchers(DispatcherType.ERROR)
                        .permitAll()
                        .requestMatchers("/actuator/health/**", "/actuator/info")
                        .permitAll()
                        .requestMatchers(HttpMethod.GET, "/.well-known/jwks.json")
                        .permitAll()
                        .requestMatchers(
                                HttpMethod.POST,
                                "/api/v1/auth/register",
                                "/api/v1/auth/login",
                                "/api/v1/auth/refresh",
                                "/api/v1/auth/verify-email",
                                "/api/v1/auth/verify-email/resend",
                                "/api/v1/auth/password-reset/request",
                                "/api/v1/auth/password-reset/confirm",
                                "/api/v1/auth/oauth/google")
                        .permitAll()
                        .requestMatchers("/api/v1/auth/logout", "/api/v1/auth/oauth/google/link", "/api/v1/me/**")
                        .authenticated()
                        .anyRequest()
                        .permitAll())
                .oauth2ResourceServer(oauth2 -> oauth2.jwt(jwt -> jwt.decoder(identityJwtDecoder))
                        .authenticationEntryPoint((request, response, authException) -> {
                            String msg = authException.getMessage() != null ? authException.getMessage() : "";
                            boolean revoked = msg.contains("token_revoked") || msg.contains("revoked");
                            writeProblem(
                                    request,
                                    response,
                                    HttpStatus.UNAUTHORIZED,
                                    revoked ? "TOKEN_REVOKED" : "UNAUTHORIZED",
                                    revoked
                                            ? "Access token has been revoked. Please sign in again."
                                            : "Valid bearer access token is required.");
                        }))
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
        java.util.UUID corrUuid = parseUuidOrRandom(corrHeader);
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

    private static java.util.UUID parseUuidOrRandom(String raw) {
        if (raw != null && !raw.isBlank()) {
            try {
                return java.util.UUID.fromString(raw.trim());
            } catch (IllegalArgumentException ignored) {
                // fall through
            }
        }
        return java.util.UUID.randomUUID();
    }
}
