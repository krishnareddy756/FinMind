package com.finmind.gateway.config;

import com.finmind.common.security.HeaderSecurityConstants;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.SecurityWebFiltersOrder;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.core.context.ReactiveSecurityContextHolder;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusReactiveJwtDecoder;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.reactive.CorsConfigurationSource;
import org.springframework.web.cors.reactive.UrlBasedCorsConfigurationSource;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import reactor.core.publisher.Mono;

/**
 * Reactive RS256 JWT/JWKS authentication, Redis jti revocation enforcement, CORS restriction,
 * and RFC 9457 error handling at the API Gateway edge (ADR-007 / M2 Gate 1).
 */
@Configuration
@EnableWebFluxSecurity
public class GatewayJwtSecurityConfig {

    private static final String REVOCATION_KEY_PREFIX = "id:rev:";

    @Bean
    public ReactiveJwtDecoder gatewayReactiveJwtDecoder(GatewaySecurityProperties props) {
        NimbusReactiveJwtDecoder decoder = NimbusReactiveJwtDecoder.withJwkSetUri(props.getJwksUri())
                .jwsAlgorithm(SignatureAlgorithm.RS256)
                .build();

        OAuth2TokenValidator<Jwt> withIssuer = JwtValidators.createDefaultWithIssuer(props.getIssuer());
        OAuth2TokenValidator<Jwt> audienceValidator = jwt -> {
            List<String> audiences = jwt.getAudience();
            if (audiences != null && audiences.contains(props.getAudience())) {
                return OAuth2TokenValidatorResult.success();
            }
            return OAuth2TokenValidatorResult.failure(
                    new OAuth2Error("invalid_token", "JWT audience does not include " + props.getAudience(), null));
        };
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(withIssuer, audienceValidator));
        return decoder;
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource(GatewaySecurityProperties props) {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOrigins(props.allowedOriginsList());
        config.setAllowCredentials(true);
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of(
                "Authorization",
                "Content-Type",
                "Accept",
                "X-Correlation-Id",
                "X-Requested-With",
                "Idempotency-Key",
                "If-Match"));
        config.setExposedHeaders(List.of("X-Correlation-Id", "ETag", "Retry-After"));
        config.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }

    @Bean
    public SecurityWebFilterChain gatewaySecurityFilterChain(
            ServerHttpSecurity http,
            ReactiveJwtDecoder gatewayReactiveJwtDecoder,
            CorsConfigurationSource corsConfigurationSource,
            GatewaySecurityProperties props,
            ObjectProvider<ReactiveStringRedisTemplate> redisProvider) {

        WebFilter revocationAndIdentityFilter = (exchange, chain) -> ReactiveSecurityContextHolder.getContext()
                .mapNotNull(SecurityContext::getAuthentication)
                .filter(JwtAuthenticationToken.class::isInstance)
                .cast(JwtAuthenticationToken.class)
                .flatMap(auth -> {
                    Jwt jwt = auth.getToken();
                    String jti = jwt.getId();
                    Mono<Boolean> isRevoked = Mono.just(false);
                    ReactiveStringRedisTemplate redis = redisProvider.getIfAvailable();
                    if (props.isRevocationCheckEnabled() && redis != null && jti != null && !jti.isBlank()) {
                        isRevoked = redis.hasKey(REVOCATION_KEY_PREFIX + jti).defaultIfEmpty(false);
                    }
                    return isRevoked.flatMap(revoked -> {
                        if (Boolean.TRUE.equals(revoked)) {
                            return writeProblem(
                                    exchange,
                                    HttpStatus.UNAUTHORIZED,
                                    "TOKEN_REVOKED",
                                    "Access token has been revoked. Please sign in again.");
                        }
                        // Propagate verified user identity exclusively from validated JWT sub (never client headers)
                        ServerWebExchange mutated = exchange.mutate()
                                .request(r -> r.headers(h -> {
                                    for (String forbidden : HeaderSecurityConstants.UNTRUSTED_CLIENT_HEADERS) {
                                        h.remove(forbidden);
                                    }
                                    h.set("X-Verified-User-Id", jwt.getSubject());
                                }))
                                .build();
                        return chain.filter(mutated);
                    });
                })
                .switchIfEmpty(Mono.defer(() -> chain.filter(exchange)));

        return http.csrf(ServerHttpSecurity.CsrfSpec::disable)
                .cors(cors -> cors.configurationSource(corsConfigurationSource))
                .httpBasic(ServerHttpSecurity.HttpBasicSpec::disable)
                .formLogin(ServerHttpSecurity.FormLoginSpec::disable)
                .authorizeExchange(exchanges -> exchanges
                        .pathMatchers(HttpMethod.OPTIONS, "/**")
                        .permitAll()
                        .pathMatchers("/actuator/health/**", "/actuator/info")
                        .permitAll()
                        .pathMatchers(HttpMethod.GET, "/.well-known/jwks.json")
                        .permitAll()
                        .pathMatchers(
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
                        .pathMatchers("/api/v1/**")
                        .authenticated()
                        .anyExchange()
                        .permitAll())
                .oauth2ResourceServer(oauth2 -> oauth2.jwt(jwt -> jwt.jwtDecoder(gatewayReactiveJwtDecoder))
                        .authenticationEntryPoint((exchange, ex) -> writeProblem(
                                exchange,
                                HttpStatus.UNAUTHORIZED,
                                "UNAUTHORIZED",
                                "Valid RS256 bearer access token is required.")))
                .exceptionHandling(ex -> ex.accessDeniedHandler((exchange, denied) -> writeProblem(
                        exchange,
                        HttpStatus.FORBIDDEN,
                        "FORBIDDEN",
                        "You do not have permission to access this resource.")))
                .addFilterAfter(revocationAndIdentityFilter, SecurityWebFiltersOrder.AUTHENTICATION)
                .build();
    }

    public static Mono<Void> writeProblem(
            ServerWebExchange exchange, HttpStatus status, String errorCode, String detail) {
        ServerHttpResponse response = exchange.getResponse();
        String corrId = response.getHeaders().getFirst(HeaderSecurityConstants.CORRELATION_ID_HEADER);
        if (corrId == null || corrId.isBlank()) {
            corrId = UUID.randomUUID().toString();
            response.getHeaders().set(HeaderSecurityConstants.CORRELATION_ID_HEADER, corrId);
        }
        String path = exchange.getRequest().getURI().getPath();
        response.setStatusCode(status);
        response.getHeaders().setContentType(MediaType.parseMediaType("application/problem+json"));
        String typeSlug = errorCode.toLowerCase().replace('_', '-');
        String json = """
                {"type":"https://api.finmind.app/errors/%s","title":"%s","status":%d,"detail":"%s","instance":"%s","errorCode":"%s","correlationId":"%s","timestamp":"%s","retryable":%s,"fieldErrors":[],"failedSources":[]}
                """
                .formatted(
                        typeSlug,
                        status.getReasonPhrase(),
                        status.value(),
                        detail.replace("\"", "'"),
                        path != null ? path.replace("\"", "") : "",
                        errorCode,
                        corrId,
                        Instant.now(),
                        status == HttpStatus.TOO_MANY_REQUESTS);
        DataBuffer buffer = response.bufferFactory().wrap(json.trim().getBytes(StandardCharsets.UTF_8));
        return response.writeWith(Mono.just(buffer));
    }
}
