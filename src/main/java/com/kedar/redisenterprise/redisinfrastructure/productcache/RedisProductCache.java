package com.kedar.redisenterprise.redisinfrastructure.productcache;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kedar.redisenterprise.product.InvalidCachedProductException;
import com.kedar.redisenterprise.product.ProductCache;
import com.kedar.redisenterprise.product.ProductCacheException;
import com.kedar.redisenterprise.product.ProductResponse;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.UUID;

@Component
public class RedisProductCache implements ProductCache {

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final ProductCacheKeys keys;
    private final ProductCacheProperties properties;

    public RedisProductCache(
            StringRedisTemplate redisTemplate,
            ObjectMapper objectMapper,
            ProductCacheKeys keys,
            ProductCacheProperties properties) {
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
        this.keys = keys;
        this.properties = properties;
    }

    @Override
    public Optional<ProductResponse> findById(UUID productId) {
        final String json;
        try {
            json = redisTemplate.opsForValue().get(keys.product(productId));
        } catch (DataAccessException exception) {
            throw cacheFailure(ProductCacheException.Operation.READ, productId, exception);
        }

        if (json == null) {
            return Optional.empty();
        }

        try {
            return Optional.of(objectMapper.readValue(json, ProductResponse.class));
        } catch (JsonProcessingException exception) {
            throw new InvalidCachedProductException(productId, exception);
        }
    }

    @Override
    public void put(ProductResponse product) {
        final String json;
        try {
            json = objectMapper.writeValueAsString(product);
        } catch (JsonProcessingException exception) {
            throw cacheFailure(ProductCacheException.Operation.WRITE, product.id(), exception);
        }

        try {
            redisTemplate.opsForValue().set(
                    keys.product(product.id()),
                    json,
                    properties.ttl());
        } catch (DataAccessException exception) {
            throw cacheFailure(ProductCacheException.Operation.WRITE, product.id(), exception);
        }
    }

    @Override
    public void evict(UUID productId) {
        try {
            redisTemplate.delete(keys.product(productId));
        } catch (DataAccessException exception) {
            throw cacheFailure(ProductCacheException.Operation.EVICT, productId, exception);
        }
    }

    private static ProductCacheException cacheFailure(
            ProductCacheException.Operation operation,
            UUID productId,
            Exception cause) {
        return new ProductCacheException(
                operation,
                "Product cache " + operation.name().toLowerCase() + " failed for product " + productId,
                cause);
    }
}
