package com.kedar.redisenterprise.redisinfrastructure.ratelimit;

import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;

@Component
public final class OrderRateLimitKeys {

    private final OrderRateLimitProperties properties;
    private final Clock clock;

    public OrderRateLimitKeys(OrderRateLimitProperties properties, Clock clock) {
        this.properties = properties;
        this.clock = clock;
    }

    public String fixedWindow(String username) {
        long windowSeconds = properties.fixedWindow().toSeconds();
        Instant now = clock.instant();
        long windowStartEpochSecond = Math.floorDiv(now.getEpochSecond(), windowSeconds) * windowSeconds;
        return properties.keyPrefix() + ":fixed:" + username + ':' + windowStartEpochSecond;
    }

    public String slidingWindow(String username) {
        return properties.keyPrefix() + ":sliding:" + username;
    }

    public String tokenBucket(String username) {
        return properties.keyPrefix() + ":token:" + username;
    }
}
