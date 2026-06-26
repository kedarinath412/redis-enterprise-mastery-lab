package com.kedar.redisenterprise.redisinfrastructure.demo;

import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;

@Service
public class RedisDemoService {

    private static final String DEMO_MESSAGE = "Redis is a data-structure server";

    private final StringRedisTemplate redisTemplate;
    private final RedisDemoKeys keys;
    private final RedisDemoProperties properties;

    public RedisDemoService(
            StringRedisTemplate redisTemplate,
            RedisDemoKeys keys,
            RedisDemoProperties properties) {
        this.redisTemplate = redisTemplate;
        this.keys = keys;
        this.properties = properties;
    }

    public RedisDemoResponse initialize() {
        deleteKnownDemoKeys();
        initializeStrings();
        initializeProductHash();
        initializeRecentOrdersList();
        initializeActiveUsersSet();
        initializeCustomerSpendSortedSet();
        return read();
    }

    public RedisDemoResponse read() {
        Map<String, Long> ttlByStructure = readTtls();
        boolean initialized = ttlByStructure.values().stream().allMatch(ttl -> ttl != null && ttl > 0);

        String stringValue = redisTemplate.opsForValue().get(keys.stringMessage());
        Long counter = parseCounter(redisTemplate.opsForValue().get(keys.stringCounter()));

        HashOperations<String, String, String> hashOperations = redisTemplate.opsForHash();
        Map<String, String> productHash = Collections.unmodifiableMap(
                new TreeMap<>(hashOperations.entries(keys.productHash())));

        List<String> recentOrderIds = immutableList(
                redisTemplate.opsForList().range(keys.recentOrdersList(), 0, properties.recentOrderLimit() - 1L));

        List<String> activeUserIds = new ArrayList<>(nullToEmptySet(
                redisTemplate.opsForSet().members(keys.activeUsersSet())));
        activeUserIds.sort(String::compareTo);

        Set<ZSetOperations.TypedTuple<String>> tuples = redisTemplate.opsForZSet()
                .reverseRangeWithScores(keys.customerSpendSortedSet(), 0, -1);
        List<RedisDemoLeaderboardEntry> leaderboard = nullToEmptySet(tuples).stream()
                .filter(tuple -> tuple.getValue() != null && tuple.getScore() != null)
                .map(tuple -> new RedisDemoLeaderboardEntry(tuple.getValue(), tuple.getScore()))
                .toList();

        return new RedisDemoResponse(
                initialized,
                stringValue,
                counter,
                productHash,
                recentOrderIds,
                List.copyOf(activeUserIds),
                leaderboard,
                ttlByStructure);
    }

    private void deleteKnownDemoKeys() {
        keys.all().forEach(redisTemplate::delete);
    }

    private void initializeStrings() {
        redisTemplate.opsForValue().set(keys.stringMessage(), DEMO_MESSAGE, properties.ttl());
        redisTemplate.opsForValue().set(keys.stringCounter(), "0", properties.ttl());
        redisTemplate.opsForValue().increment(keys.stringCounter());
    }

    private void initializeProductHash() {
        HashOperations<String, String, String> hashOperations = redisTemplate.opsForHash();
        Map<String, String> product = new LinkedHashMap<>();
        product.put("sku", "LAPTOP-PRO-16");
        product.put("name", "Professional Laptop 16");
        product.put("price", "2499.00");
        product.put("active", "true");
        hashOperations.putAll(keys.productHash(), product);
        expireOrThrow(keys.productHash());
    }

    private void initializeRecentOrdersList() {
        redisTemplate.opsForList().leftPush(keys.recentOrdersList(), "order-1001");
        redisTemplate.opsForList().leftPush(keys.recentOrdersList(), "order-1002");
        redisTemplate.opsForList().leftPush(keys.recentOrdersList(), "order-1003");
        redisTemplate.opsForList().trim(keys.recentOrdersList(), 0, properties.recentOrderLimit() - 1L);
        expireOrThrow(keys.recentOrdersList());
    }

    private void initializeActiveUsersSet() {
        redisTemplate.opsForSet().add(
                keys.activeUsersSet(),
                "user-101",
                "user-102",
                "user-103");
        expireOrThrow(keys.activeUsersSet());
    }

    private void initializeCustomerSpendSortedSet() {
        redisTemplate.opsForZSet().add(keys.customerSpendSortedSet(), "customer-101", 4_750.0);
        redisTemplate.opsForZSet().incrementScore(keys.customerSpendSortedSet(), "customer-101", 250.0);
        redisTemplate.opsForZSet().add(keys.customerSpendSortedSet(), "customer-102", 4_250.0);
        redisTemplate.opsForZSet().add(keys.customerSpendSortedSet(), "customer-103", 3_500.0);
        expireOrThrow(keys.customerSpendSortedSet());
    }

    private void expireOrThrow(String key) {
        Boolean expirationApplied = redisTemplate.expire(key, properties.ttl());
        if (!Boolean.TRUE.equals(expirationApplied)) {
            throw new IllegalStateException("Failed to apply expiration to a Redis demo key");
        }
    }

    private Map<String, Long> readTtls() {
        Map<String, Long> ttlByStructure = new LinkedHashMap<>();
        keys.namedKeys().forEach((name, key) -> ttlByStructure.put(
                name,
                redisTemplate.getExpire(key, TimeUnit.SECONDS)));
        return Collections.unmodifiableMap(ttlByStructure);
    }

    private static Long parseCounter(String value) {
        return value == null ? null : Long.valueOf(value);
    }

    private static List<String> immutableList(List<String> values) {
        return values == null ? List.of() : List.copyOf(values);
    }

    private static <T> Set<T> nullToEmptySet(Set<T> values) {
        return values == null ? Set.of() : values;
    }
}
