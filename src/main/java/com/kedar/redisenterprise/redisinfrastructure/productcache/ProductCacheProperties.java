package com.kedar.redisenterprise.redisinfrastructure.productcache;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

@Validated
@ConfigurationProperties("app.redis.product-cache")
public record ProductCacheProperties(
        @NotBlank
        @Pattern(
                regexp = "^[^\\s:]+(?::[^\\s:]+)*$",
                message = "must contain non-empty colon-delimited segments without whitespace")
        String keyPrefix,
        @NotNull Duration ttl) {

    @AssertTrue(message = "app.redis.product-cache.ttl must be greater than zero")
    public boolean isTtlPositive() {
        return ttl != null && !ttl.isZero() && !ttl.isNegative();
    }
}
