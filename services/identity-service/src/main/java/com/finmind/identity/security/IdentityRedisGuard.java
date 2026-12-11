package com.finmind.identity.security;

import com.finmind.common.web.FinMindApiException;
import com.finmind.identity.config.AuthPolicyProperties;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * Redis-backed security controls for identity-service (ADR-007 / M2 Gates 1 & 2):
 * - id:rev:<jti> access-token revocation denylist (TTL = remaining access token lifetime)
 * - id:rl:auth:<ip> IP-based authentication rate limiting (10 req/min, atomic INCR+EXPIRE Lua script)
 * - id:vfy:cd:<userId> & id:vfy:win:<userId> verification resend cooldown (60s) & window (3/15m)
 */
@Component
public class IdentityRedisGuard {

    public static final String REVOCATION_KEY_PREFIX = "id:rev:";
    private static final String AUTH_RL_PREFIX = "id:rl:auth:";
    private static final String RESEND_COOLDOWN_PREFIX = "id:vfy:cd:";
    private static final String RESEND_WINDOW_PREFIX = "id:vfy:win:";
    private static final DefaultRedisScript<Long> INCREMENT_WITH_TTL_SCRIPT = new DefaultRedisScript<>(
            "local c = redis.call('INCR', KEYS[1]); "
                    + "if c == 1 or redis.call('TTL', KEYS[1]) < 0 then "
                    + "redis.call('EXPIRE', KEYS[1], tonumber(ARGV[1])); "
                    + "end; "
                    + "return c;",
            Long.class);

    private final ObjectProvider<StringRedisTemplate> redisProvider;
    private final AuthPolicyProperties properties;

    public IdentityRedisGuard(
            ObjectProvider<StringRedisTemplate> redisProvider, AuthPolicyProperties properties) {
        this.redisProvider = redisProvider;
        this.properties = properties;
    }

    public void revokeAccessTokenJti(String jti, Instant expiresAt, Instant now) {
        if (jti == null || jti.isBlank()) {
            return;
        }
        StringRedisTemplate redis = redisProvider.getIfAvailable();
        if (redis == null) {
            return;
        }
        Duration remaining = expiresAt != null ? Duration.between(now, expiresAt) : properties.getAccessTokenTtl();
        if (remaining.isNegative() || remaining.isZero()) {
            return;
        }
        redis.opsForValue().set(REVOCATION_KEY_PREFIX + jti, "1", remaining);
    }

    public void revokeAccessTokenJti(UUID jti, Instant now) {
        if (jti != null) {
            revokeAccessTokenJti(jti.toString(), now.plus(properties.getAccessTokenTtl()), now);
        }
    }

    public boolean isAccessTokenRevoked(String jti) {
        if (jti == null || jti.isBlank()) {
            return false;
        }
        StringRedisTemplate redis = redisProvider.getIfAvailable();
        if (redis == null) {
            return false;
        }
        return Boolean.TRUE.equals(redis.hasKey(REVOCATION_KEY_PREFIX + jti));
    }

    public void enforceAuthIpRateLimit(String clientIp) {
        StringRedisTemplate redis = redisProvider.getIfAvailable();
        if (redis == null) {
            return;
        }
        String normalizedIp = (clientIp == null || clientIp.isBlank()) ? "unknown" : clientIp.trim();
        String key = AUTH_RL_PREFIX + normalizedIp;
        Long count = redis.execute(INCREMENT_WITH_TTL_SCRIPT, List.of(key), "60");
        if (count != null && count > properties.getAuthRateLimitPerMinute()) {
            throw new FinMindApiException(
                    HttpStatus.TOO_MANY_REQUESTS,
                    "RATE_LIMIT_EXCEEDED",
                    "Too many authentication requests. Please wait a minute and try again.",
                    true);
        }
    }

    public void enforceResendVerificationLimits(UUID userId) {
        StringRedisTemplate redis = redisProvider.getIfAvailable();
        if (redis == null) {
            return;
        }
        String cooldownKey = RESEND_COOLDOWN_PREFIX + userId;
        if (Boolean.TRUE.equals(redis.hasKey(cooldownKey))) {
            throw new FinMindApiException(
                    HttpStatus.TOO_MANY_REQUESTS,
                    "RATE_LIMIT_EXCEEDED",
                    "Please wait 60 seconds before requesting another verification email.",
                    true);
        }
        String windowKey = RESEND_WINDOW_PREFIX + userId;
        long windowSeconds = Math.max(1L, properties.getResendWindow().toSeconds());
        Long count = redis.execute(INCREMENT_WITH_TTL_SCRIPT, List.of(windowKey), String.valueOf(windowSeconds));
        if (count != null && count > properties.getResendMaxPerWindow()) {
            throw new FinMindApiException(
                    HttpStatus.TOO_MANY_REQUESTS,
                    "RATE_LIMIT_EXCEEDED",
                    "Maximum verification email resend limit reached. Try again later.",
                    true);
        }
        redis.opsForValue().set(cooldownKey, "1", properties.getResendCooldown());
    }
}
