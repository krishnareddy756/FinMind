package com.finmind.gateway.filter;

import com.finmind.common.security.HeaderSecurityConstants;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;
import org.springframework.core.Ordered;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

/**
 * Edge security hygiene filter (public-api-overview.md §2, ADR-007):
 * 1. Blocks all external requests to /internal/** with RFC 9457 403 INTERNAL_ROUTE_FORBIDDEN.
 * 2. Strips untrusted client identity headers (X-User-Id, X-User-Roles, X-Internal-*).
 * 3. Preserves or mints UUIDv4 X-Correlation-Id on every request and response.
 */
@Component
public class EdgeSecurityWebFilter implements WebFilter, Ordered {

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        ServerHttpRequest request = exchange.getRequest();
        UUID correlationId = parseOrGenerateCorrelationId(
                request.getHeaders().getFirst(HeaderSecurityConstants.CORRELATION_ID_HEADER));

        ServerHttpResponse response = exchange.getResponse();
        response.getHeaders().set(HeaderSecurityConstants.CORRELATION_ID_HEADER, correlationId.toString());
        response.getHeaders().set("X-Content-Type-Options", "nosniff");
        response.getHeaders().set("Referrer-Policy", "no-referrer");

        String path = request.getURI().getPath();
        if (path != null && path.startsWith("/internal/")) {
            return writeForbiddenProblem(response, path, correlationId);
        }

        ServerHttpRequest sanitized = request.mutate()
                .headers(headers -> {
                    for (String forbidden : HeaderSecurityConstants.UNTRUSTED_CLIENT_HEADERS) {
                        headers.remove(forbidden);
                    }
                    headers.set(HeaderSecurityConstants.CORRELATION_ID_HEADER, correlationId.toString());
                })
                .build();

        return chain.filter(exchange.mutate().request(sanitized).build());
    }

    private Mono<Void> writeForbiddenProblem(ServerHttpResponse response, String path, UUID correlationId) {
        response.setStatusCode(HttpStatus.FORBIDDEN);
        response.getHeaders().setContentType(MediaType.parseMediaType("application/problem+json"));
        String json = """
                {"type":"https://api.finmind.app/errors/internal-route-forbidden","title":"Forbidden","status":403,"detail":"Internal service endpoints are not externally accessible.","instance":"%s","errorCode":"INTERNAL_ROUTE_FORBIDDEN","correlationId":"%s","timestamp":"%s","retryable":false,"fieldErrors":[],"failedSources":[]}
                """.formatted(path.replace("\"", ""), correlationId, Instant.now());
        DataBuffer buffer = response.bufferFactory().wrap(json.trim().getBytes(StandardCharsets.UTF_8));
        return response.writeWith(Mono.just(buffer));
    }

    private static UUID parseOrGenerateCorrelationId(String raw) {
        if (raw != null && !raw.isBlank()) {
            try {
                return UUID.fromString(raw.trim());
            } catch (IllegalArgumentException ignored) {
                // Mint fresh UUIDv4 on invalid input
            }
        }
        return UUID.randomUUID();
    }
}
