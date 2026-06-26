package com.kedar.redisenterprise.redisinfrastructure.demo;

import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
public final class RedisDemoKeys {

    private final String prefix;

    public RedisDemoKeys(RedisDemoProperties properties) {
        String configuredPrefix = properties.keyPrefix();
        this.prefix = configuredPrefix.endsWith(":")
                ? configuredPrefix.substring(0, configuredPrefix.length() - 1)
                : configuredPrefix;
    }

    public String stringMessage() {
        return key("string:message");
    }

    public String stringCounter() {
        return key("string:counter");
    }

    public String productHash() {
        return key("hash:product:1001");
    }

    public String recentOrdersList() {
        return key("list:recent-orders");
    }

    public String activeUsersSet() {
        return key("set:active-users");
    }

    public String customerSpendSortedSet() {
        return key("zset:customer-spend");
    }

    public Map<String, String> namedKeys() {
        Map<String, String> keys = new LinkedHashMap<>();
        keys.put("stringMessage", stringMessage());
        keys.put("stringCounter", stringCounter());
        keys.put("productHash", productHash());
        keys.put("recentOrders", recentOrdersList());
        keys.put("activeUsers", activeUsersSet());
        keys.put("customerSpend", customerSpendSortedSet());
        return Collections.unmodifiableMap(keys);
    }

    public List<String> all() {
        return List.copyOf(namedKeys().values());
    }

    private String key(String suffix) {
        return prefix + ':' + suffix;
    }
}
