package com.kedar.redisenterprise.redisinfrastructure.ratelimit;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.util.UUID;

@Component
public class SlidingWindowOrderRateLimiter {

    private final StringRedisTemplate redisTemplate;
    private final OrderRateLimitProperties properties;
    private final OrderRateLimitKeys keys;
    private final Clock clock;

    public SlidingWindowOrderRateLimiter(
            StringRedisTemplate redisTemplate,
            OrderRateLimitProperties properties,
            OrderRateLimitKeys keys,
            Clock clock) {
        this.redisTemplate = redisTemplate;
        this.properties = properties;
        this.keys = keys;
        this.clock = clock;
    }

    public RateLimitResult check(String username) {
        String key = keys.slidingWindow(username);
        long nowMillis = clock.millis();
        long cutoffMillis = nowMillis - properties.slidingWindow().toMillis();

        redisTemplate.opsForZSet().removeRangeByScore(key, 0, cutoffMillis);
        Long count = redisTemplate.opsForZSet().zCard(key);
        if (count == null) {
            throw new IllegalStateException("Redis did not return a sliding-window count.");
        }

        long limit = properties.slidingWindowLimit();
        if (count >= limit) {
            return new RateLimitResult(
                    false,
                    RateLimitAlgorithm.SLIDING,
                    limit,
                    0,
                    retryAfterSeconds(key, properties.slidingWindow()),
                    key);
        }

        String member = nowMillis + ":" + UUID.randomUUID();
        redisTemplate.opsForZSet().add(key, member, nowMillis);
        redisTemplate.expire(key, properties.slidingWindow());

        return new RateLimitResult(
                true,
                RateLimitAlgorithm.SLIDING,
                limit,
                Math.max(0L, limit - count - 1L),
                retryAfterSeconds(key, properties.slidingWindow()),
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
