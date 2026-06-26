package com.kedar.redisenterprise.redisinfrastructure.demo;

import java.util.List;
import java.util.Map;

public record RedisDemoResponse(
        boolean initialized,
        String stringValue,
        Long counter,
        Map<String, String> productHash,
        List<String> recentOrderIds,
        List<String> activeUserIds,
        List<RedisDemoLeaderboardEntry> customerLeaderboard,
        Map<String, Long> ttlSecondsByStructure) {
}
