package com.kedar.redisenterprise.redisinfrastructure.productcache;

import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
public final class ProductCacheKeys {

    private final String prefix;

    public ProductCacheKeys(ProductCacheProperties properties) {
        this.prefix = properties.keyPrefix();
    }

    public String product(UUID productId) {
        return prefix + ':' + productId;
    }
}
