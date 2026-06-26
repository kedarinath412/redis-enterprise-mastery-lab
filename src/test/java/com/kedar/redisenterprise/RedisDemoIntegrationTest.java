package com.kedar.redisenterprise;

import com.kedar.redisenterprise.redisinfrastructure.demo.RedisDemoExceptionHandler;
import com.kedar.redisenterprise.redisinfrastructure.demo.RedisDemoKeys;
import com.kedar.redisenterprise.redisinfrastructure.demo.RedisDemoResponse;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.data.redis.connection.DataType;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class RedisDemoIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine")
            .withDatabaseName("order_platform_redis_demo_test")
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
        registry.add("app.redis.demo.ttl", () -> "2m");
        registry.add("app.redis.demo.recent-order-limit", () -> 2);
    }

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private StringRedisTemplate redisTemplate;

    @Autowired
    private RedisDemoKeys keys;

    @Autowired
    private RedisDemoExceptionHandler exceptionHandler;

    @BeforeEach
    void removeDemoState() {
        keys.all().forEach(redisTemplate::delete);
    }

    @Test
    void getIsReadOnlyAndReturnsAnEmptySnapshotBeforeInitialization() {
        RedisDemoResponse firstRead = getDemo();
        RedisDemoResponse secondRead = getDemo();

        assertThat(firstRead.initialized()).isFalse();
        assertThat(firstRead.stringValue()).isNull();
        assertThat(firstRead.counter()).isNull();
        assertThat(firstRead.productHash()).isEmpty();
        assertThat(firstRead.recentOrderIds()).isEmpty();
        assertThat(firstRead.activeUserIds()).isEmpty();
        assertThat(firstRead.customerLeaderboard()).isEmpty();
        assertThat(firstRead.ttlSecondsByStructure()).hasSize(6);
        assertThat(firstRead.ttlSecondsByStructure().values()).containsOnly(-2L);
        assertThat(secondRead).isEqualTo(firstRead);
        assertThat(keys.all()).allSatisfy(key -> assertThat(redisTemplate.hasKey(key)).isFalse());
    }

    @Test
    void postInitializesEveryStructureWithBoundsAndExpirations() {
        RedisDemoResponse initialized = postDemo();

        assertThat(initialized.initialized()).isTrue();
        assertThat(initialized.stringValue()).isEqualTo("Redis is a data-structure server");
        assertThat(initialized.counter()).isEqualTo(1L);
        assertThat(initialized.productHash()).containsExactlyInAnyOrderEntriesOf(Map.of(
                "sku", "LAPTOP-PRO-16",
                "name", "Professional Laptop 16",
                "price", "2499.00",
                "active", "true"));
        assertThat(initialized.recentOrderIds()).containsExactly("order-1003", "order-1002");
        assertThat(initialized.activeUserIds()).containsExactly("user-101", "user-102", "user-103");
        assertThat(initialized.customerLeaderboard())
                .extracting(entry -> entry.customerId())
                .containsExactly("customer-101", "customer-102", "customer-103");
        assertThat(initialized.customerLeaderboard())
                .extracting(entry -> entry.score())
                .containsExactly(5_000.0, 4_250.0, 3_500.0);
        assertThat(initialized.ttlSecondsByStructure()).hasSize(6);
        assertThat(initialized.ttlSecondsByStructure().values())
                .allSatisfy(ttl -> assertThat(ttl).isBetween(1L, 120L));

        assertRedisTypes();
    }

    @Test
    void getDoesNotMutateAndRepeatedPostRestoresTheSameState() {
        RedisDemoResponse firstPost = postDemo();
        RedisDemoResponse firstGet = getDemo();
        RedisDemoResponse secondGet = getDemo();
        RedisDemoResponse secondPost = postDemo();

        assertSameBusinessState(firstPost, firstGet);
        assertSameBusinessState(firstGet, secondGet);
        assertSameBusinessState(firstPost, secondPost);
    }

    @Test
    void redisFailureHandlerReturnsAServiceUnavailableProblem() {
        HttpServletRequest request = new MockHttpServletRequest("GET", "/redis/demo");

        ProblemDetail problem = exceptionHandler.handleRedisUnavailable(request);

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE.value());
        assertThat(problem.getTitle()).isEqualTo("Redis unavailable");
        assertThat(problem.getDetail()).isEqualTo("The Redis demonstration is temporarily unavailable.");
        assertThat(problem.getProperties()).containsEntry("dependency", "redis");
    }

    private RedisDemoResponse getDemo() {
        ResponseEntity<RedisDemoResponse> response = restTemplate.getForEntity(
                "/redis/demo",
                RedisDemoResponse.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        return response.getBody();
    }

    private RedisDemoResponse postDemo() {
        ResponseEntity<RedisDemoResponse> response = restTemplate.postForEntity(
                "/redis/demo",
                null,
                RedisDemoResponse.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        return response.getBody();
    }

    private void assertRedisTypes() {
        assertThat(redisTemplate.type(keys.stringMessage())).isEqualTo(DataType.STRING);
        assertThat(redisTemplate.type(keys.stringCounter())).isEqualTo(DataType.STRING);
        assertThat(redisTemplate.type(keys.productHash())).isEqualTo(DataType.HASH);
        assertThat(redisTemplate.type(keys.recentOrdersList())).isEqualTo(DataType.LIST);
        assertThat(redisTemplate.type(keys.activeUsersSet())).isEqualTo(DataType.SET);
        assertThat(redisTemplate.type(keys.customerSpendSortedSet())).isEqualTo(DataType.ZSET);
    }

    private static void assertSameBusinessState(RedisDemoResponse expected, RedisDemoResponse actual) {
        assertThat(actual.initialized()).isEqualTo(expected.initialized());
        assertThat(actual.stringValue()).isEqualTo(expected.stringValue());
        assertThat(actual.counter()).isEqualTo(expected.counter());
        assertThat(actual.productHash()).isEqualTo(expected.productHash());
        assertThat(actual.recentOrderIds()).isEqualTo(expected.recentOrderIds());
        assertThat(actual.activeUserIds()).isEqualTo(expected.activeUserIds());
        assertThat(actual.customerLeaderboard()).isEqualTo(expected.customerLeaderboard());
    }
}
