package com.kedar.redisenterprise.product;

import java.util.UUID;

public class InvalidCachedProductException extends ProductCacheException {

    private final UUID productId;

    public InvalidCachedProductException(UUID productId, Throwable cause) {
        super(Operation.READ, "Cached product could not be deserialized", cause);
        this.productId = productId;
    }

    public UUID getProductId() {
        return productId;
    }
}
