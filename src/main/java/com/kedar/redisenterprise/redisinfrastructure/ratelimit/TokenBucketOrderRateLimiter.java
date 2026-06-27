package com.kedar.redisenterprise.redisinfrastructure.ratelimit;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.List;

@Component
public class TokenBucketOrderRateLimiter {

    private static final DefaultRedisScript<List> TOKEN_BUCKET_SCRIPT = new DefaultRedisScript<>("""
            local key = KEYS[1]
            local nowMillis = tonumber(ARGV[1])
            local capacity = tonumber(ARGV[2])
            local refillTokensPerMillis = tonumber(ARGV[3])
            local cost = tonumber(ARGV[4])
            local ttlSeconds = tonumber(ARGV[5])
            local refillTokensPerSecond = tonumber(ARGV[6])

            local tokens = tonumber(redis.call('HGET', key, 'tokens'))
            local lastRefillMillis = tonumber(redis.call('HGET', key, 'lastRefillMillis'))

            -- Missing state means this user has a fresh, full bucket.
            if tokens == nil or lastRefillMillis == nil then
              tokens = capacity
              lastRefillMillis = nowMillis
            end

            -- Refill is based on elapsed time since the last decision, capped
            -- at capacity so an idle user can burst only up to bucket size.
            local elapsedMillis = math.max(0, nowMillis - lastRefillMillis)
            local earnedTokens = elapsedMillis * refillTokensPerMillis
            local refilledTokens = math.min(capacity, tokens + earnedTokens)

            local allowed = 0
            local retryAfterSeconds = 0
            local newTokens = refilledTokens

            -- Refill and consume happen in one Lua script so two concurrent
            -- requests cannot both spend the same last token.
            if refilledTokens >= cost then
              allowed = 1
              newTokens = refilledTokens - cost
            else
              local missingTokens = cost - refilledTokens
              retryAfterSeconds = math.ceil(missingTokens / refillTokensPerSecond)
            end

            redis.call('HSET', key, 'tokens', tostring(newTokens), 'lastRefillMillis', tostring(nowMillis))
            redis.call('EXPIRE', key, ttlSeconds)

            return { allowed, capacity, math.floor(newTokens), retryAfterSeconds }
            """, List.class);

    private final StringRedisTemplate redisTemplate;
    private final OrderRateLimitProperties properties;
    private final OrderRateLimitKeys keys;
    private final Clock clock;

    public TokenBucketOrderRateLimiter(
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
        // One Redis Hash stores the user's bucket: tokens + lastRefillMillis.
        // Lua owns the full read/refill/consume/write decision atomically.
        String key = keys.tokenBucket(username);
        double refillTokensPerMillis = (double) properties.tokenBucketRefillTokens()
                / properties.tokenBucketRefillPeriod().toMillis();
        double refillTokensPerSecond = refillTokensPerMillis * 1_000.0;

        // The script returns primitive values to keep Java deserialization simple:
        // allowed flag, capacity, floored remaining tokens, and retry-after seconds.
        List<?> values = redisTemplate.execute(
                TOKEN_BUCKET_SCRIPT,
                List.of(key),
                Long.toString(clock.millis()),
                Long.toString(properties.tokenBucketCapacity()),
                Double.toString(refillTokensPerMillis),
                Long.toString(properties.tokenBucketCost()),
                Long.toString(properties.tokenBucketTtl().toSeconds()),
                Double.toString(refillTokensPerSecond));

        if (values == null || values.size() != 4) {
            throw new IllegalStateException("Redis did not return a token-bucket decision.");
        }

        boolean allowed = longValue(values.get(0)) == 1L;
        long limit = longValue(values.get(1));
        long remaining = longValue(values.get(2));
        long retryAfterSeconds = longValue(values.get(3));

        return new RateLimitResult(
                allowed,
                RateLimitAlgorithm.TOKEN_BUCKET,
                limit,
                remaining,
                retryAfterSeconds,
                key);
    }

    private static long longValue(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        return Long.parseLong(value.toString());
    }
}
