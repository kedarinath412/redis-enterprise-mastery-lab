package com.kedar.redisenterprise.order;

import com.kedar.redisenterprise.redisinfrastructure.ratelimit.OrderRateLimiter;
import com.kedar.redisenterprise.redisinfrastructure.ratelimit.RateLimitAlgorithm;
import com.kedar.redisenterprise.redisinfrastructure.ratelimit.RateLimitExceededException;
import com.kedar.redisenterprise.redisinfrastructure.ratelimit.RateLimitResult;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.UUID;

@Service
public class OrderService {

    private final Clock clock;
    private final OrderRateLimiter orderRateLimiter;

    public OrderService(Clock clock, OrderRateLimiter orderRateLimiter) {
        this.clock = clock;
        this.orderRateLimiter = orderRateLimiter;
    }

    public OrderResponse create(String username, OrderCreateRequest request, RateLimitAlgorithm algorithm) {
        RateLimitResult rateLimit = orderRateLimiter.check(username, algorithm);
        if (!rateLimit.allowed()) {
            throw new RateLimitExceededException(rateLimit);
        }

        return new OrderResponse(
                UUID.randomUUID(),
                username,
                request.productId(),
                request.quantity(),
                "ACCEPTED",
                clock.instant());
    }
}
