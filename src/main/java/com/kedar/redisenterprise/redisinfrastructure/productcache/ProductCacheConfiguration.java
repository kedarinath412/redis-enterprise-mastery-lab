package com.kedar.redisenterprise.redisinfrastructure.productcache;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kedar.redisenterprise.product.ProductCacheNames;
import com.kedar.redisenterprise.product.ProductCacheMetrics;
import com.kedar.redisenterprise.product.ProductResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.CachingConfigurer;
import org.springframework.cache.interceptor.CacheErrorHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.serializer.Jackson2JsonRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializationContext;

import java.time.Clock;
import java.util.Map;

@Configuration
public class ProductCacheConfiguration implements CachingConfigurer {

    private static final Logger LOGGER = LoggerFactory.getLogger(ProductCacheConfiguration.class);

    private final ProductCacheMetrics cacheMetrics;

    public ProductCacheConfiguration(ProductCacheMetrics cacheMetrics) {
        this.cacheMetrics = cacheMetrics;
    }

    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    public CacheManager cacheManager(
            RedisConnectionFactory connectionFactory,
            ObjectMapper objectMapper,
            ProductCacheProperties properties) {
        Jackson2JsonRedisSerializer<ProductResponse> serializer =
                new Jackson2JsonRedisSerializer<>(objectMapper, ProductResponse.class);

        RedisCacheConfiguration productCacheConfiguration = RedisCacheConfiguration.defaultCacheConfig()
                .disableCachingNullValues()
                .entryTtl(properties.ttl())
                .computePrefixWith(cacheName -> properties.keyPrefix() + ':')
                .serializeValuesWith(RedisSerializationContext.SerializationPair.fromSerializer(serializer));

        return RedisCacheManager.builder(connectionFactory)
                .cacheDefaults(productCacheConfiguration)
                .withInitialCacheConfigurations(Map.of(
                        ProductCacheNames.PRODUCTS,
                        productCacheConfiguration))
                .transactionAware()
                .build();
    }

    @Override
    public CacheErrorHandler errorHandler() {
        return new ProductCacheErrorHandler(cacheMetrics);
    }

    private static final class ProductCacheErrorHandler implements CacheErrorHandler {

        private final ProductCacheMetrics cacheMetrics;

        private ProductCacheErrorHandler(ProductCacheMetrics cacheMetrics) {
            this.cacheMetrics = cacheMetrics;
        }

        @Override
        public void handleCacheGetError(RuntimeException exception, Cache cache, Object key) {
            cacheMetrics.recordReadError();
            LOGGER.debug("Product cache get failed; method execution will continue: cache={}, key={}",
                    cache.getName(),
                    key,
                    exception);
        }

        @Override
        public void handleCachePutError(RuntimeException exception, Cache cache, Object key, Object value) {
            cacheMetrics.recordWriteError();
            LOGGER.debug("Product cache put failed after method execution: cache={}, key={}",
                    cache.getName(),
                    key,
                    exception);
        }

        @Override
        public void handleCacheEvictError(RuntimeException exception, Cache cache, Object key) {
            cacheMetrics.recordEvictionError();
            LOGGER.debug("Product cache eviction failed after method execution: cache={}, key={}",
                    cache.getName(),
                    key,
                    exception);
        }

        @Override
        public void handleCacheClearError(RuntimeException exception, Cache cache) {
            LOGGER.debug("Product cache clear failed: cache={}", cache.getName(), exception);
        }
    }
}
