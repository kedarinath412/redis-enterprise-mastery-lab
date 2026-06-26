package com.kedar.redisenterprise.redisinfrastructure.demo;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

@Validated
@ConfigurationProperties("app.redis.demo")
public record RedisDemoProperties(
        @NotBlank String keyPrefix,
        @NotNull Duration ttl,
        @Min(1) @Max(100) int recentOrderLimit) {

    @AssertTrue(message = "app.redis.demo.ttl must be greater than zero")
    public boolean isTtlPositive() {
        return ttl != null && !ttl.isZero() && !ttl.isNegative();
    }
}
