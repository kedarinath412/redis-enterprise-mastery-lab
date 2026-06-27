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
        // One Redis String counter is used for each user and fixed time bucket.
        // A new bucket creates a new key, while old buckets disappear through TTL.
        String key = keys.fixedWindow(username);

        // INCR is atomic in Redis: concurrent app instances share one counter and
        // receive serialized counts such as 1, 2, 3 for the same key.
        Long count = redisTemplate.opsForValue().increment(key);
        if (count == null) {
            throw new IllegalStateException("Redis did not return a fixed-window counter value.");
        }
        if (count == 1L) {
            // Attach expiration only when the counter is first created. Resetting
            // TTL on every request would turn the fixed bucket into a moving one.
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
