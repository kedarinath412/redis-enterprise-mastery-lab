package com.kedar.redisenterprise.auth;

public record SessionUserResponse(
        String username,
        String sessionId,
        boolean authenticated) {
}
