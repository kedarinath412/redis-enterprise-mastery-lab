package com.kedar.redisenterprise.product;

import java.util.Optional;
import java.util.UUID;

public interface ProductCache {

    Optional<ProductResponse> findById(UUID productId);

    void put(ProductResponse product);

    void evict(UUID productId);
}
