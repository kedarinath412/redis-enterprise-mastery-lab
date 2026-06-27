package com.kedar.redisenterprise.order;

import java.time.Instant;
import java.util.UUID;

public record OrderResponse(
        UUID orderId,
        String username,
        UUID productId,
        int quantity,
        String status,
        Instant acceptedAt) {
}
