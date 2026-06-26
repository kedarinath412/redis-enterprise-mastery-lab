package com.kedar.redisenterprise;

import com.kedar.redisenterprise.product.InvalidCachedProductException;
import com.kedar.redisenterprise.product.ProductCache;
import com.kedar.redisenterprise.product.ProductCreateRequest;
import com.kedar.redisenterprise.product.ProductResponse;
import com.kedar.redisenterprise.product.ProductUpdateRequest;
import com.kedar.redisenterprise.redisinfrastructure.productcache.ProductCacheKeys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.data.redis.connection.DataType;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// Testcontainers supplies real PostgreSQL and Redis processes, so these tests verify
// serialization, network commands, Liquibase migrations, and SQL behavior together.
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ProductLookupIntegrationTest {

    // This stable UUID comes from the Liquibase seed change set and makes the expected result deterministic.
    private static final UUID SEEDED_PRODUCT_ID =
            UUID.fromString("10000000-0000-0000-0000-000000000001");

    // Static containers are started once for this test class instead of once per test method.
    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine")
            .withDatabaseName("order_platform_product_lookup_test")
            .withUsername("test_user")
            .withPassword("test_password");

    @Container
    static final GenericContainer<?> REDIS = new GenericContainer<>(DockerImageName.parse("redis:7.4-alpine"))
            .withExposedPorts(6379);

    // Container ports are assigned dynamically. These properties point Spring Boot at the
    // actual test dependencies before the application context starts.
    @DynamicPropertySource
    static void configureDependencies(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
        registry.add("app.redis.product-cache.ttl", () -> "2m");
    }

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private ProductCache productCache;

    @Autowired
    private ProductCacheKeys productCacheKeys;

    @Autowired
    private StringRedisTemplate redisTemplate;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void removeCachedProduct() {
        // Tests must not depend on cache state left by a previous test method.
        redisTemplate.delete(productCacheKeys.product(SEEDED_PRODUCT_ID));
    }

    @AfterEach
    void restoreSeededProduct() {
        // Tests that mutate PostgreSQL restore the seed value for the next independent test.
        jdbcTemplate.update(
                "UPDATE products SET name = ?, description = ?, price = ?, active = TRUE, version = 0 WHERE id = ?",
                "Professional Laptop 16",
                "High-performance laptop for engineering workloads",
                new BigDecimal("2499.00"),
                SEEDED_PRODUCT_ID);
        redisTemplate.delete(productCacheKeys.product(SEEDED_PRODUCT_ID));
    }

    @Test
    void cacheMissReturnsSeededProductAndPopulatesRedis() {
        // Act: call the real HTTP endpoint through the random embedded-server port.
        ResponseEntity<ProductResponse> response = restTemplate.getForEntity(
                "/products/{id}",
                ProductResponse.class,
                SEEDED_PRODUCT_ID);

        // Assert the public API contract rather than the internal JPA entity.
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().id()).isEqualTo(SEEDED_PRODUCT_ID);
        assertThat(response.getBody().sku()).isEqualTo("LAPTOP-PRO-16");
        assertThat(response.getBody().name()).isEqualTo("Professional Laptop 16");
        assertThat(response.getBody().price()).isEqualByComparingTo(new BigDecimal("2499.00"));
        assertThat(response.getBody().active()).isTrue();
        assertThat(response.getBody().version()).isZero();
        assertThat(response.getBody().updatedAt()).isNotNull();
        // A successful miss must leave a reconstructable snapshot in Redis.
        assertThat(redisTemplate.type(productCacheKeys.product(SEEDED_PRODUCT_ID)))
                .isEqualTo(DataType.STRING);
    }

    @Test
    void returnsProblemDetailWhenProductDoesNotExist() {
        // Arrange an identifier that is valid UUID syntax but has no database row.
        UUID missingProductId = UUID.fromString("ffffffff-ffff-ffff-ffff-ffffffffffff");

        // Act: Spring deserializes the RFC 9457 error response into ProblemDetail.
        ResponseEntity<ProblemDetail> response = restTemplate.getForEntity(
                "/products/{id}",
                ProblemDetail.class,
                missingProductId);

        // A confirmed missing row is 404; dependency failures must not be mislabeled as absence.
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getTitle()).isEqualTo("Product not found");
        assertThat(response.getBody().getDetail())
                .isEqualTo("No product exists with the requested identifier.");
        assertThat(response.getBody().getProperties()).containsEntry("productId", missingProductId.toString());
        // Phase 2 deliberately does not negative-cache a 404.
        assertThat(redisTemplate.hasKey(productCacheKeys.product(missingProductId))).isFalse();
    }

    @Test
    void secondRequestUsesCachedSnapshotUntilTheKeyIsEvicted() {
        ProductResponse firstResponse = getProduct(SEEDED_PRODUCT_ID);

        // Change PostgreSQL behind the cache. A cache hit should still return the earlier snapshot.
        updateProductName("Name changed in PostgreSQL");
        ProductResponse cachedResponse = getProduct(SEEDED_PRODUCT_ID);

        assertThat(cachedResponse.name()).isEqualTo(firstResponse.name());

        // Removing the exact cache key forces the next request through the miss path.
        redisTemplate.delete(productCacheKeys.product(SEEDED_PRODUCT_ID));
        ProductResponse refreshedResponse = getProduct(SEEDED_PRODUCT_ID);

        assertThat(refreshedResponse.name()).isEqualTo("Name changed in PostgreSQL");
    }

    @Test
    void expirationTurnsTheNextRequestIntoAMissAndRefreshesTheSnapshot() throws InterruptedException {
        getProduct(SEEDED_PRODUCT_ID);
        updateProductName("Name loaded after expiration");

        // Shorten only this test key's lifetime so the test remains fast while exercising real Redis expiration.
        redisTemplate.expire(productCacheKeys.product(SEEDED_PRODUCT_ID), Duration.ofMillis(100));
        awaitKeyExpiration(productCacheKeys.product(SEEDED_PRODUCT_ID));

        ProductResponse refreshedResponse = getProduct(SEEDED_PRODUCT_ID);

        assertThat(refreshedResponse.name()).isEqualTo("Name loaded after expiration");
        assertThat(redisTemplate.getExpire(productCacheKeys.product(SEEDED_PRODUCT_ID)))
                .isBetween(1L, 120L);
    }

    @Test
    void malformedCachedJsonIsRecoveredThroughTheHttpRequestFlow() {
        // Bypass the adapter to simulate a corrupt or schema-incompatible cached value.
        redisTemplate.opsForValue().set(
                productCacheKeys.product(SEEDED_PRODUCT_ID),
                "{not-valid-json");

        ProductResponse response = getProduct(SEEDED_PRODUCT_ID);

        assertThat(response.sku()).isEqualTo("LAPTOP-PRO-16");
        // The invalid value should have been replaced by valid JSON with a fresh TTL.
        assertThat(redisTemplate.opsForValue().get(productCacheKeys.product(SEEDED_PRODUCT_ID)))
                .contains("\"sku\":\"LAPTOP-PRO-16\"");
        assertThat(redisTemplate.getExpire(productCacheKeys.product(SEEDED_PRODUCT_ID)))
                .isBetween(1L, 120L);
    }

    @Test
    void cacheMetricsAreAvailableThroughActuator() {
        ResponseEntity<String> response = restTemplate.getForEntity(
                "/actuator/metrics/product.cache.operation.errors",
                String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody())
                .contains("\"name\":\"product.cache.operation.errors\"")
                .contains("\"statistic\":\"COUNT\"");
    }

    @Test
    void createProductWritesPostgresAndWarmsRedisCache() {
        ProductCreateRequest request = new ProductCreateRequest(
                "CACHE-CREATE-01",
                "Cache Created Product",
                "Created through the Phase 3 product API",
                new BigDecimal("49.99"),
                true);

        ResponseEntity<ProductResponse> response = restTemplate.postForEntity(
                "/products",
                request,
                ProductResponse.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(response.getHeaders().getLocation()).isNotNull();
        assertThat(response.getBody()).isNotNull();
        UUID createdProductId = response.getBody().id();

        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM products WHERE id = ? AND sku = ?",
                Integer.class,
                createdProductId,
                "CACHE-CREATE-01")).isEqualTo(1);
        assertThat(redisTemplate.opsForValue().get(productCacheKeys.product(createdProductId)))
                .contains("\"sku\":\"CACHE-CREATE-01\"");
    }

    @Test
    void updateProductEvictsStaleRedisSnapshotAndNextReadReloadsPostgres() {
        getProduct(SEEDED_PRODUCT_ID);
        assertThat(redisTemplate.hasKey(productCacheKeys.product(SEEDED_PRODUCT_ID))).isTrue();

        ProductUpdateRequest request = new ProductUpdateRequest(
                "Updated Through Spring Cache",
                "Updated through the Phase 3 product API",
                new BigDecimal("2199.00"),
                true);
        ResponseEntity<ProductResponse> updateResponse = restTemplate.exchange(
                "/products/{id}",
                HttpMethod.PUT,
                new HttpEntity<>(request),
                ProductResponse.class,
                SEEDED_PRODUCT_ID);

        assertThat(updateResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(updateResponse.getBody()).isNotNull();
        assertThat(updateResponse.getBody().name()).isEqualTo("Updated Through Spring Cache");
        assertThat(redisTemplate.hasKey(productCacheKeys.product(SEEDED_PRODUCT_ID))).isFalse();

        ProductResponse refreshedResponse = getProduct(SEEDED_PRODUCT_ID);

        assertThat(refreshedResponse.name()).isEqualTo("Updated Through Spring Cache");
        assertThat(redisTemplate.hasKey(productCacheKeys.product(SEEDED_PRODUCT_ID))).isTrue();
    }

    @Test
    void deleteProductEvictsRedisSnapshotAndSubsequentReadReturnsNotFound() {
        ProductResponse createdProduct = createProduct("CACHE-DELETE-01");
        getProduct(createdProduct.id());
        assertThat(redisTemplate.hasKey(productCacheKeys.product(createdProduct.id()))).isTrue();

        ResponseEntity<Void> deleteResponse = restTemplate.exchange(
                "/products/{id}",
                HttpMethod.DELETE,
                HttpEntity.EMPTY,
                Void.class,
                createdProduct.id());

        assertThat(deleteResponse.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(redisTemplate.hasKey(productCacheKeys.product(createdProduct.id()))).isFalse();

        ResponseEntity<ProblemDetail> missingResponse = restTemplate.getForEntity(
                "/products/{id}",
                ProblemDetail.class,
                createdProduct.id());
        assertThat(missingResponse.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void redisAdapterRoundTripsJsonStringWithConfiguredTtl() {
        // Arrange a complete cache read model without involving JPA.
        ProductResponse product = cachedProductFixture();

        // Act: write through the cache port and read through the same public boundary.
        productCache.put(product);

        // The equality assertion proves JSON preserves every record component on round trip.
        assertThat(productCache.findById(SEEDED_PRODUCT_ID)).contains(product);
        // Inspecting Redis directly proves the adapter chose a String rather than a Hash.
        assertThat(redisTemplate.type(productCacheKeys.product(SEEDED_PRODUCT_ID)))
                .isEqualTo(DataType.STRING);
        // The test override is two minutes; a positive value no greater than 120 proves expiration was attached.
        assertThat(redisTemplate.getExpire(productCacheKeys.product(SEEDED_PRODUCT_ID)))
                .isBetween(1L, 120L);
        // Human-readable JSON is expected, while polymorphic Java type metadata is intentionally absent.
        assertThat(redisTemplate.opsForValue().get(productCacheKeys.product(SEEDED_PRODUCT_ID)))
                .contains("\"sku\":\"LAPTOP-PRO-16\"")
                .doesNotContain("@class");
    }

    @Test
    void redisAdapterClassifiesMalformedJsonAsInvalidCachedProduct() {
        // Arrange corruption by bypassing the adapter and writing invalid JSON directly to Redis.
        redisTemplate.opsForValue().set(
                productCacheKeys.product(SEEDED_PRODUCT_ID),
                "{not-valid-json");

        // The adapter must distinguish bad cached data from an ordinary cache miss.
        assertThatThrownBy(() -> productCache.findById(SEEDED_PRODUCT_ID))
                .isInstanceOf(InvalidCachedProductException.class)
                .satisfies(exception -> assertThat(((InvalidCachedProductException) exception).getProductId())
                        .isEqualTo(SEEDED_PRODUCT_ID));
    }

    private static ProductResponse cachedProductFixture() {
        // A fixed timestamp avoids nondeterministic equality failures caused by Instant.now().
        return new ProductResponse(
                SEEDED_PRODUCT_ID,
                "LAPTOP-PRO-16",
                "Professional Laptop 16",
                "High-performance laptop for engineering workloads",
                new BigDecimal("2499.00"),
                true,
                0L,
                Instant.parse("2026-06-24T12:00:00Z"));
    }

    private ProductResponse getProduct(UUID productId) {
        ResponseEntity<ProductResponse> response = restTemplate.getForEntity(
                "/products/{id}",
                ProductResponse.class,
                productId);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        return response.getBody();
    }

    private ProductResponse createProduct(String sku) {
        ProductCreateRequest request = new ProductCreateRequest(
                sku,
                "Temporary Product",
                "Temporary product for cache write testing",
                new BigDecimal("9.99"),
                true);
        ResponseEntity<ProductResponse> response = restTemplate.postForEntity(
                "/products",
                request,
                ProductResponse.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(response.getBody()).isNotNull();
        return response.getBody();
    }

    private void updateProductName(String name) {
        assertThat(jdbcTemplate.update(
                "UPDATE products SET name = ? WHERE id = ?",
                name,
                SEEDED_PRODUCT_ID)).isEqualTo(1);
    }

    private void awaitKeyExpiration(String key) throws InterruptedException {
        // Redis expiration is asynchronous, so poll with a strict deadline instead of assuming exact timing.
        long deadline = System.nanoTime() + Duration.ofSeconds(2).toNanos();
        while (Boolean.TRUE.equals(redisTemplate.hasKey(key)) && System.nanoTime() < deadline) {
            Thread.sleep(20);
        }
        assertThat(redisTemplate.hasKey(key)).isFalse();
    }
}
