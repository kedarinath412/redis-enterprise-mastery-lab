package com.kedar.redisenterprise.redisinfrastructure.ratelimit;

import org.springframework.stereotype.Service;

@Service
public class OrderRateLimiter {

    private final FixedWindowOrderRateLimiter fixedWindowOrderRateLimiter;
    private final SlidingWindowOrderRateLimiter slidingWindowOrderRateLimiter;
    private final TokenBucketOrderRateLimiter tokenBucketOrderRateLimiter;

    public OrderRateLimiter(
            FixedWindowOrderRateLimiter fixedWindowOrderRateLimiter,
            SlidingWindowOrderRateLimiter slidingWindowOrderRateLimiter,
            TokenBucketOrderRateLimiter tokenBucketOrderRateLimiter) {
        this.fixedWindowOrderRateLimiter = fixedWindowOrderRateLimiter;
        this.slidingWindowOrderRateLimiter = slidingWindowOrderRateLimiter;
        this.tokenBucketOrderRateLimiter = tokenBucketOrderRateLimiter;
    }

    public RateLimitResult check(String username, RateLimitAlgorithm algorithm) {
        return switch (algorithm) {
            case FIXED -> fixedWindowOrderRateLimiter.check(username);
            case SLIDING -> slidingWindowOrderRateLimiter.check(username);
            case TOKEN_BUCKET -> tokenBucketOrderRateLimiter.check(username);
        };
    }
}
