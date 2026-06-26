package com.kedar.redisenterprise.product;

import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.CachePut;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

@Service
public class ProductService {

    private final ProductRepository productRepository;
    private final Clock clock;

    public ProductService(ProductRepository productRepository, Clock clock) {
        this.productRepository = productRepository;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    @Cacheable(cacheNames = ProductCacheNames.PRODUCTS, key = "#productId")
    public ProductResponse getById(UUID productId) {
        return productRepository.findById(productId)
                .map(ProductResponse::from)
                .orElseThrow(() -> new ProductNotFoundException(productId));
    }

    @Transactional
    @CachePut(cacheNames = ProductCacheNames.PRODUCTS, key = "#result.id")
    public ProductResponse create(ProductCreateRequest request) {
        if (productRepository.findBySku(request.sku()).isPresent()) {
            throw new ProductSkuAlreadyExistsException(request.sku());
        }

        Instant now = clock.instant();
        ProductEntity product = ProductEntity.create(
                UUID.randomUUID(),
                request.sku(),
                request.name(),
                request.description(),
                request.price(),
                request.active(),
                now);
        return ProductResponse.from(productRepository.saveAndFlush(product));
    }

    @Transactional
    @CacheEvict(cacheNames = ProductCacheNames.PRODUCTS, key = "#productId")
    public ProductResponse update(UUID productId, ProductUpdateRequest request) {
        ProductEntity product = productRepository.findById(productId)
                .orElseThrow(() -> new ProductNotFoundException(productId));
        product.update(
                request.name(),
                request.description(),
                request.price(),
                request.active(),
                clock.instant());
        return ProductResponse.from(productRepository.saveAndFlush(product));
    }

    @Transactional
    @CacheEvict(cacheNames = ProductCacheNames.PRODUCTS, key = "#productId")
    public void delete(UUID productId) {
        ProductEntity product = productRepository.findById(productId)
                .orElseThrow(() -> new ProductNotFoundException(productId));
        productRepository.delete(product);
        productRepository.flush();
    }
}
