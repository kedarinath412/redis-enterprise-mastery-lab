package com.kedar.redisenterprise;

import com.kedar.redisenterprise.auth.LoginRequest;
import com.kedar.redisenterprise.auth.SessionUserResponse;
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
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AuthSessionIntegrationTest {

    private static final String SESSION_NAMESPACE = "rem:test:session";

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine")
            .withDatabaseName("order_platform_auth_session_test")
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
        registry.add("spring.session.redis.namespace", () -> SESSION_NAMESPACE);
        registry.add("spring.session.timeout", () -> "30m");
    }

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private StringRedisTemplate redisTemplate;

    @Test
    void loginCreatesRedisBackedSessionAndMeReadsItFromCookie() {
        ResponseEntity<SessionUserResponse> loginResponse = login("kedar");

        assertThat(loginResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(loginResponse.getBody()).isNotNull();
        assertThat(loginResponse.getBody().username()).isEqualTo("kedar");
        assertThat(loginResponse.getBody().authenticated()).isTrue();
        assertThat(loginResponse.getBody().sessionId()).isNotBlank();

        String cookie = sessionCookie(loginResponse);
        ResponseEntity<SessionUserResponse> meResponse = restTemplate.exchange(
                "/me",
                HttpMethod.GET,
                withCookie(cookie),
                SessionUserResponse.class);

        assertThat(meResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(meResponse.getBody()).isNotNull();
        assertThat(meResponse.getBody().username()).isEqualTo("kedar");
        assertThat(meResponse.getBody().sessionId()).isEqualTo(loginResponse.getBody().sessionId());

        Set<String> sessionKeys = redisTemplate.keys(SESSION_NAMESPACE + ":sessions:*");
        assertThat(sessionKeys).isNotEmpty();
        assertThat(sessionKeys)
                .anySatisfy(key -> assertThat(redisTemplate.type(key)).isEqualTo(DataType.HASH));
    }

    @Test
    void meWithoutSessionCookieReturnsUnauthorizedProblem() {
        ResponseEntity<ProblemDetail> response = restTemplate.getForEntity(
                "/me",
                ProblemDetail.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getTitle()).isEqualTo("Unauthenticated");
    }

    @Test
    void logoutInvalidatesSession() {
        ResponseEntity<SessionUserResponse> loginResponse = login("kedar");
        String cookie = sessionCookie(loginResponse);

        ResponseEntity<Void> logoutResponse = restTemplate.exchange(
                "/logout",
                HttpMethod.POST,
                withCookie(cookie),
                Void.class);

        assertThat(logoutResponse.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);

        ResponseEntity<ProblemDetail> meResponse = restTemplate.exchange(
                "/me",
                HttpMethod.GET,
                withCookie(cookie),
                ProblemDetail.class);

        assertThat(meResponse.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    private ResponseEntity<SessionUserResponse> login(String username) {
        return restTemplate.postForEntity(
                "/login",
                new LoginRequest(username),
                SessionUserResponse.class);
    }

    private static HttpEntity<Void> withCookie(String cookie) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(HttpHeaders.COOKIE, cookie);
        return new HttpEntity<>(headers);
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
