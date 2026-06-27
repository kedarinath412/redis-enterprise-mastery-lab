package com.kedar.redisenterprise.redisinfrastructure.ratelimit;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;

@Component
public class FixedWindowOrderRateLimiter {

    private final StringRedisTemplate redisTemplate;
    private final OrderRateLimitProperties properties;
    private final OrderRateLimitKeys keys;

    public FixedWindowOrderRateLimiter(
            StringRedisTemplate redisTemplate,
            OrderRateLimitProperties properties,
            OrderRateLimitKeys keys) {
        this.redisTemplate = redisTemplate;
        this.properties = properties;
        this.keys = keys;
    }

    public RateLimitResult check(String username) {
        String key = keys.fixedWindow(username);
        Long count = redisTemplate.opsForValue().increment(key);
        if (count == null) {
            throw new IllegalStateException("Redis did not return a fixed-window counter value.");
        }
        if (count == 1L) {
            redisTemplate.expire(key, properties.fixedWindow());
        }

        long limit = properties.fixedWindowLimit();
        long retryAfterSeconds = retryAfterSeconds(key, properties.fixedWindow());
        long remaining = Math.max(0L, limit - count);
        return new RateLimitResult(
                count <= limit,
                RateLimitAlgorithm.FIXED,
                limit,
                remaining,
                retryAfterSeconds,
                key);
    }

    private long retryAfterSeconds(String key, Duration fallback) {
        Long ttlSeconds = redisTemplate.getExpire(key);
        if (ttlSeconds == null || ttlSeconds < 0) {
            return fallback.toSeconds();
        }
        return Math.max(1L, ttlSeconds);
    }
}
