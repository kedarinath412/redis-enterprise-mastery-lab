package com.kedar.redisenterprise.redisinfrastructure.ratelimit;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

@Validated
@ConfigurationProperties("app.redis.order-rate-limit")
public record OrderRateLimitProperties(
        @NotBlank
        @Pattern(
                regexp = "^[^\\s:]+(?::[^\\s:]+)*$",
                message = "must contain non-empty colon-delimited segments without whitespace")
        String keyPrefix,
        @Min(1) long fixedWindowLimit,
        @NotNull Duration fixedWindow,
        @Min(1) long slidingWindowLimit,
        @NotNull Duration slidingWindow,
        @Min(1) long tokenBucketCapacity,
        @Min(1) long tokenBucketRefillTokens,
        @NotNull Duration tokenBucketRefillPeriod,
        @Min(1) long tokenBucketCost,
        @NotNull Duration tokenBucketTtl) {

    @AssertTrue(message = "app.redis.order-rate-limit.fixed-window must be greater than zero")
    public boolean isFixedWindowPositive() {
        return fixedWindow != null && !fixedWindow.isZero() && !fixedWindow.isNegative();
    }

    @AssertTrue(message = "app.redis.order-rate-limit.sliding-window must be greater than zero")
    public boolean isSlidingWindowPositive() {
        return slidingWindow != null && !slidingWindow.isZero() && !slidingWindow.isNegative();
    }

    @AssertTrue(message = "app.redis.order-rate-limit.token-bucket-refill-period must be greater than zero")
    public boolean isTokenBucketRefillPeriodPositive() {
        return tokenBucketRefillPeriod != null
                && !tokenBucketRefillPeriod.isZero()
                && !tokenBucketRefillPeriod.isNegative();
    }

    @AssertTrue(message = "app.redis.order-rate-limit.token-bucket-ttl must be greater than zero")
    public boolean isTokenBucketTtlPositive() {
        return tokenBucketTtl != null && !tokenBucketTtl.isZero() && !tokenBucketTtl.isNegative();
    }
}
