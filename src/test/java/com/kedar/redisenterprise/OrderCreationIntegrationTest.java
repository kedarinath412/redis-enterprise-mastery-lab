package com.kedar.redisenterprise;

import com.kedar.redisenterprise.auth.LoginRequest;
import com.kedar.redisenterprise.auth.SessionUserResponse;
import com.kedar.redisenterprise.order.OrderCreateRequest;
import com.kedar.redisenterprise.order.OrderResponse;
import com.kedar.redisenterprise.redisinfrastructure.ratelimit.OrderRateLimitKeys;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.data.redis.connection.DataType;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class OrderCreationIntegrationTest {

    private static final UUID SEEDED_PRODUCT_ID =
            UUID.fromString("10000000-0000-0000-0000-000000000001");

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine")
            .withDatabaseName("order_platform_order_creation_test")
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
        registry.add("spring.session.redis.namespace", () -> "rem:test:order-session");
        registry.add("app.redis.order-rate-limit.key-prefix", () -> "rem:test:ratelimit:orders");
        registry.add("app.redis.order-rate-limit.fixed-window-limit", () -> 2);
        registry.add("app.redis.order-rate-limit.fixed-window", () -> "30s");
        registry.add("app.redis.order-rate-limit.sliding-window-limit", () -> 2);
        registry.add("app.redis.order-rate-limit.sliding-window", () -> "30s");
        registry.add("app.redis.order-rate-limit.token-bucket-capacity", () -> 2);
        registry.add("app.redis.order-rate-limit.token-bucket-refill-tokens", () -> 1);
        registry.add("app.redis.order-rate-limit.token-bucket-refill-period", () -> "10s");
        registry.add("app.redis.order-rate-limit.token-bucket-cost", () -> 1);
        registry.add("app.redis.order-rate-limit.token-bucket-ttl", () -> "30s");
    }

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private StringRedisTemplate redisTemplate;

    @Autowired
    private OrderRateLimitKeys rateLimitKeys;

    @Test
    void postOrderRequiresAuthenticatedSession() {
        ResponseEntity<ProblemDetail> response = restTemplate.postForEntity(
                "/orders",
                new OrderCreateRequest(SEEDED_PRODUCT_ID, 1),
                ProblemDetail.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getTitle()).isEqualTo("Unauthenticated");
    }

    @Test
    void postOrderUsesUsernameFromSession() {
        String cookie = loginAndSessionCookie("kedar");
        OrderCreateRequest request = new OrderCreateRequest(SEEDED_PRODUCT_ID, 2);

        ResponseEntity<OrderResponse> response = restTemplate.exchange(
                "/orders",
                HttpMethod.POST,
                withCookie(cookie, request),
                OrderResponse.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(response.getHeaders().getLocation()).isNotNull();
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().orderId()).isNotNull();
        assertThat(response.getBody().username()).isEqualTo("kedar");
        assertThat(response.getBody().productId()).isEqualTo(SEEDED_PRODUCT_ID);
        assertThat(response.getBody().quantity()).isEqualTo(2);
        assertThat(response.getBody().status()).isEqualTo("ACCEPTED");
        assertThat(response.getBody().acceptedAt()).isNotNull();
    }

    @Test
    void fixedWindowLimiterRejectsAfterConfiguredLimit() {
        String cookie = loginAndSessionCookie("fixed-window-user");

        ResponseEntity<OrderResponse> first = postOrder(cookie);
        ResponseEntity<OrderResponse> second = postOrder(cookie);
        ResponseEntity<ProblemDetail> third = restTemplate.exchange(
                "/orders?limiter=fixed",
                HttpMethod.POST,
                withCookie(cookie, new OrderCreateRequest(SEEDED_PRODUCT_ID, 1)),
                ProblemDetail.class);

        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(second.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(third.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(third.getBody()).isNotNull();
        assertThat(third.getBody().getTitle()).isEqualTo("Order rate limit exceeded");
        assertThat(third.getBody().getProperties())
                .containsEntry("algorithm", "fixed")
                .containsEntry("limit", 2)
                .containsEntry("remaining", 0);

        String key = rateLimitKeys.fixedWindow("fixed-window-user");
        assertThat(redisTemplate.type(key)).isEqualTo(DataType.STRING);
        assertThat(redisTemplate.opsForValue().get(key)).isEqualTo("3");
        assertThat(redisTemplate.getExpire(key)).isBetween(1L, 30L);
    }

    @Test
    void slidingWindowLimiterStoresRecentRequestsInSortedSet() {
        String cookie = loginAndSessionCookie("sliding-window-user");

        ResponseEntity<OrderResponse> first = postOrder(cookie, "sliding");
        ResponseEntity<OrderResponse> second = postOrder(cookie, "sliding");
        ResponseEntity<ProblemDetail> third = restTemplate.exchange(
                "/orders?limiter=sliding",
                HttpMethod.POST,
                withCookie(cookie, new OrderCreateRequest(SEEDED_PRODUCT_ID, 1)),
                ProblemDetail.class);

        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(second.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(third.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(third.getBody()).isNotNull();
        assertThat(third.getBody().getProperties())
                .containsEntry("algorithm", "sliding")
                .containsEntry("limit", 2)
                .containsEntry("remaining", 0);

        String key = rateLimitKeys.slidingWindow("sliding-window-user");
        assertThat(redisTemplate.type(key)).isEqualTo(DataType.ZSET);
        assertThat(redisTemplate.opsForZSet().zCard(key)).isEqualTo(2);
        assertThat(redisTemplate.getExpire(key)).isBetween(1L, 30L);
    }

    @Test
    void tokenBucketLimiterUsesLuaToUpdateHashStateAtomically() {
        String cookie = loginAndSessionCookie("token-bucket-user");

        ResponseEntity<OrderResponse> first = postOrder(cookie, "token-bucket");
        ResponseEntity<OrderResponse> second = postOrder(cookie, "token-bucket");
        ResponseEntity<ProblemDetail> third = restTemplate.exchange(
                "/orders?limiter=token-bucket",
                HttpMethod.POST,
                withCookie(cookie, new OrderCreateRequest(SEEDED_PRODUCT_ID, 1)),
                ProblemDetail.class);

        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(second.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(third.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(third.getBody()).isNotNull();
        assertThat(third.getBody().getProperties())
                .containsEntry("algorithm", "token-bucket")
                .containsEntry("limit", 2)
                .containsEntry("remaining", 0);

        String key = rateLimitKeys.tokenBucket("token-bucket-user");
        assertThat(redisTemplate.type(key)).isEqualTo(DataType.HASH);
        assertThat(redisTemplate.opsForHash().entries(key))
                .containsKeys("tokens", "lastRefillMillis");
        assertThat(redisTemplate.getExpire(key)).isBetween(1L, 30L);
    }

    private String loginAndSessionCookie(String username) {
        ResponseEntity<SessionUserResponse> response = restTemplate.postForEntity(
                "/login",
                new LoginRequest(username),
                SessionUserResponse.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        return sessionCookie(response);
    }

    private ResponseEntity<OrderResponse> postOrder(String cookie) {
        return postOrder(cookie, "fixed");
    }

    private ResponseEntity<OrderResponse> postOrder(String cookie, String limiter) {
        return restTemplate.exchange(
                "/orders?limiter=" + limiter,
                HttpMethod.POST,
                withCookie(cookie, new OrderCreateRequest(SEEDED_PRODUCT_ID, 1)),
                OrderResponse.class);
    }

    private static HttpEntity<OrderCreateRequest> withCookie(String cookie, OrderCreateRequest request) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(HttpHeaders.COOKIE, cookie);
        return new HttpEntity<>(request, headers);
    }

    private static String sessionCookie(ResponseEntity<?> response) {
        List<String> cookies = response.getHeaders().get(HttpHeaders.SET_COOKIE);
        assertThat(cookies).isNotNull();
        return cookies.stream()
                .filter(cookie -> cookie.startsWith("SESSION="))
                .map(cookie -> cookie.split(";", 2)[0])
                .findFirst()
                .orElseThrow(() -> new AssertionError("SESSION cookie was not returned"));
    }
}
