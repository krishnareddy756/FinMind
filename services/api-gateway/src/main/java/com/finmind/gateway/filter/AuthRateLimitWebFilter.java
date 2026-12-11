package com.finmind.gateway.filter;

import com.finmind.gateway.config.GatewayJwtSecurityConfig;
import com.finmind.gateway.config.GatewaySecurityProperties;
import java.net.InetSocketAddress;
import java.util.List;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.Ordered;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

/**
 * Edge Redis IP rate limiting for /api/v1/auth/** endpoints (M2 Gate 2: 10 requests/minute).
 * Uses an atomic Lua script so INCR and EXPIRE cannot split under concurrent bursts or cancelled requests.
 */
@Component
public class AuthRateLimitWebFilter implements WebFilter, Ordered {

    private static final String KEY_PREFIX = "gw:rl:auth:";
    private static final DefaultRedisScript<Long> INCREMENT_WITH_TTL_SCRIPT = new DefaultRedisScript<>(
            "local c = redis.call('INCR', KEYS[1]); "
                    + "if c == 1 or redis.call('TTL', KEYS[1]) < 0 then "
                    + "redis.call('EXPIRE', KEYS[1], tonumber(ARGV[1])); "
                    + "end; "
                    + "return c;",
            Long.class);

    private final GatewaySecurityProperties props;
    private final ObjectProvider<ReactiveStringRedisTemplate> redisProvider;

    public AuthRateLimitWebFilter(
            GatewaySecurityProperties props, ObjectProvider<ReactiveStringRedisTemplate> redisProvider) {
        this.props = props;
        this.redisProvider = redisProvider;
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE + 10;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        if (!props.isRateLimitEnabled()) {
            return chain.filter(exchange);
        }
        String path = exchange.getRequest().getURI().getPath();
        if (path == null || !path.startsWith("/api/v1/auth/")) {
            return chain.filter(exchange);
        }
        ReactiveStringRedisTemplate redis = redisProvider.getIfAvailable();
        if (redis == null) {
            return chain.filter(exchange);
        }

        String clientIp = resolveClientIp(exchange);
        String key = KEY_PREFIX + clientIp;
        return redis.execute(INCREMENT_WITH_TTL_SCRIPT, List.of(key), List.of("60"))
                .next()
                .flatMap(count -> {
                    if (count > props.getAuthRateLimitPerMinute()) {
                        exchange.getResponse().getHeaders().set(HttpHeaders.RETRY_AFTER, "60");
                        return GatewayJwtSecurityConfig.writeProblem(
                                exchange,
                                HttpStatus.TOO_MANY_REQUESTS,
                                "RATE_LIMIT_EXCEEDED",
                                "Too many authentication requests from this client. Retry after 60 seconds.");
                    }
                    return chain.filter(exchange);
                });
    }

    private static String resolveClientIp(ServerWebExchange exchange) {
        String forwarded = exchange.getRequest().getHeaders().getFirst("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        InetSocketAddress remote = exchange.getRequest().getRemoteAddress();
        return remote != null && remote.getAddress() != null
                ? remote.getAddress().getHostAddress()
                : "unknown";
    }
}
