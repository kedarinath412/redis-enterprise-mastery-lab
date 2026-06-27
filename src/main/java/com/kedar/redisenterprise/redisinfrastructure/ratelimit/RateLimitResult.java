package com.kedar.redisenterprise.redisinfrastructure.ratelimit;

public record RateLimitResult(
        boolean allowed,
        RateLimitAlgorithm algorithm,
        long limit,
        long remaining,
        long retryAfterSeconds,
        String key) {
}
