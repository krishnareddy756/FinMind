package com.finmind.analytics.cache;

import com.finmind.analytics.config.AnalyticsPolicyProperties;
import java.time.Duration;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * Approved Redis cache boundary for analytics-service (DEC-06, analytics-service-data-model.md).
 * Strictly enforces the ana:* namespace (ana:dash:<userId>:* and ana:fx:<base>:<quote>),
 * user-scoped isolation, bounded TTLs, and safe degradation if Redis is unreachable.
 */
@Component
public class AnalyticsRedisCacheService {

    public static final String DASH_PREFIX = "ana:dash:";
    public static final String DASH_INDEX_PREFIX = "ana:dash:index:";
    public static final String FX_PREFIX = "ana:fx:";

    private static final Logger log = LoggerFactory.getLogger(AnalyticsRedisCacheService.class);

    private final ObjectProvider<StringRedisTemplate> redisTemplateProvider;
    private final JsonMapper jsonMapper;
    private final AnalyticsPolicyProperties properties;

    public AnalyticsRedisCacheService(
            ObjectProvider<StringRedisTemplate> redisTemplateProvider,
            JsonMapper jsonMapper,
            AnalyticsPolicyProperties properties) {
        this.redisTemplateProvider = redisTemplateProvider;
        this.jsonMapper = jsonMapper;
        this.properties = properties;
    }

    public <T> Optional<T> getDashboardEntry(UUID userId, String widget, String periodKey, String currency, Class<T> type) {
        StringRedisTemplate redis = redisTemplateProvider.getIfAvailable();
        if (redis == null) {
            return Optional.empty();
        }
        String key = buildDashboardKey(userId, widget, periodKey, currency);
        try {
            String raw = redis.opsForValue().get(key);
            if (raw == null || raw.isBlank()) {
                return Optional.empty();
            }
            return Optional.of(jsonMapper.readValue(raw, type));
        } catch (RuntimeException ex) {
            log.warn("Analytics Redis cache GET degraded safely (key={}): {}", key, ex.getMessage());
            return Optional.empty();
        }
    }

    public void putDashboardEntry(UUID userId, String widget, String periodKey, String currency, Object value) {
        StringRedisTemplate redis = redisTemplateProvider.getIfAvailable();
        if (redis == null || value == null) {
            return;
        }
        String key = buildDashboardKey(userId, widget, periodKey, currency);
        String indexKey = buildUserIndexKey(userId);
        Duration ttl = Duration.ofSeconds(Math.max(5L, properties.getCache().getDashboardTtlSeconds()));
        try {
            String serialized = jsonMapper.writeValueAsString(value);
            redis.opsForValue().set(key, serialized, ttl);
            redis.opsForSet().add(indexKey, key);
            redis.expire(indexKey, ttl.plusSeconds(60));
        } catch (RuntimeException ex) {
            log.warn("Analytics Redis cache PUT degraded safely (key={}): {}", key, ex.getMessage());
        }
    }

    public void evictAllForUser(UUID userId) {
        StringRedisTemplate redis = redisTemplateProvider.getIfAvailable();
        if (redis == null || userId == null) {
            return;
        }
        String indexKey = buildUserIndexKey(userId);
        try {
            Set<String> trackedKeys = redis.opsForSet().members(indexKey);
            if (trackedKeys != null && !trackedKeys.isEmpty()) {
                redis.unlink(trackedKeys);
            }
            redis.unlink(indexKey);
        } catch (RuntimeException ex) {
            log.warn("Analytics Redis cache EVICT degraded safely (userId={}): {}", userId, ex.getMessage());
        }
    }

    public <T> Optional<T> getFxRate(String baseCurrency, String quoteCurrency, Class<T> type) {
        StringRedisTemplate redis = redisTemplateProvider.getIfAvailable();
        if (redis == null) {
            return Optional.empty();
        }
        String key = buildFxKey(baseCurrency, quoteCurrency);
        try {
            String raw = redis.opsForValue().get(key);
            if (raw == null || raw.isBlank()) {
                return Optional.empty();
            }
            return Optional.of(jsonMapper.readValue(raw, type));
        } catch (RuntimeException ex) {
            log.warn("Analytics Redis FX cache GET degraded safely (key={}): {}", key, ex.getMessage());
            return Optional.empty();
        }
    }

    public void putFxRate(String baseCurrency, String quoteCurrency, Object value) {
        StringRedisTemplate redis = redisTemplateProvider.getIfAvailable();
        if (redis == null || value == null) {
            return;
        }
        String key = buildFxKey(baseCurrency, quoteCurrency);
        Duration ttl = Duration.ofSeconds(Math.max(10L, properties.getCache().getFxTtlSeconds()));
        try {
            redis.opsForValue().set(key, jsonMapper.writeValueAsString(value), ttl);
        } catch (RuntimeException ex) {
            log.warn("Analytics Redis FX cache PUT degraded safely (key={}): {}", key, ex.getMessage());
        }
    }

    public static String buildDashboardKey(UUID userId, String widget, String periodKey, String currency) {
        return DASH_PREFIX + userId + ":" + widget + ":" + periodKey + ":" + currency;
    }

    public static String buildUserIndexKey(UUID userId) {
        return DASH_INDEX_PREFIX + userId;
    }

    public static String buildFxKey(String baseCurrency, String quoteCurrency) {
        return FX_PREFIX + baseCurrency + ":" + quoteCurrency;
    }
}
