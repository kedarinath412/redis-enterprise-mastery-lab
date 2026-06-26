package com.kedar.redisenterprise;

import com.kedar.redisenterprise.product.ProductResponse;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// This class has one destructive scenario: it stops Redis. Keeping it in a separate
// application context prevents the outage from contaminating normal cache tests.
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ProductCacheFailureIntegrationTest {

    private static final UUID SEEDED_PRODUCT_ID =
            UUID.fromString("10000000-0000-0000-0000-000000000001");

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine")
            .withDatabaseName("order_platform_cache_failure_test")
            .withUsername("test_user")
            .withPassword("test_password");

    @Container
    static final GenericContainer<?> REDIS = new GenericContainer<>(DockerImageName.parse("redis:7.4-alpine"))
            .withExposedPorts(6379);

    @DynamicPropertySource
    static void configureDependencies(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
        // A short command timeout bounds how long the degraded request waits before PostgreSQL fallback.
        registry.add("spring.data.redis.timeout", () -> "200ms");
    }

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private MeterRegistry meterRegistry;

    @Test
    void redisOutageFallsBackToPostgresAndRecordsReadError() {
        double errorsBefore = lookupErrorCount();

        // Act: stop the real Redis process after Spring has established its normal configuration.
        REDIS.stop();
        ResponseEntity<ProductResponse> response = restTemplate.getForEntity(
                "/products/{id}",
                ProductResponse.class,
                SEEDED_PRODUCT_ID);

        // PostgreSQL remains authoritative, so cache failure degrades latency rather than correctness.
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().sku()).isEqualTo("LAPTOP-PRO-16");
        assertThat(lookupErrorCount()).isEqualTo(errorsBefore + 1.0);
    }

    private double lookupErrorCount() {
        return meterRegistry.get("product.cache.lookups")
                .tag("outcome", "error")
                .counter()
                .count();
    }
}
