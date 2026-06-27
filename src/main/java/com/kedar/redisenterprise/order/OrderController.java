package com.kedar.redisenterprise.order;

import com.kedar.redisenterprise.auth.UnauthenticatedSessionException;
import com.kedar.redisenterprise.redisinfrastructure.ratelimit.RateLimitAlgorithm;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;

@RestController
public class OrderController {

    private static final String USERNAME_ATTRIBUTE = "username";

    private final OrderService orderService;

    public OrderController(OrderService orderService) {
        this.orderService = orderService;
    }

    @PostMapping("/orders")
    public ResponseEntity<OrderResponse> create(
            @Valid @RequestBody OrderCreateRequest request,
            @RequestParam(defaultValue = "fixed") String limiter,
            HttpServletRequest servletRequest) {
        String username = authenticatedUsername(servletRequest);
        RateLimitAlgorithm algorithm = RateLimitAlgorithm.fromRequestValue(limiter);
        OrderResponse order = orderService.create(username, request, algorithm);
        return ResponseEntity
                .created(URI.create("/orders/" + order.orderId()))
                .body(order);
    }

    private static String authenticatedUsername(HttpServletRequest servletRequest) {
        HttpSession session = servletRequest.getSession(false);
        if (session == null) {
            throw new UnauthenticatedSessionException();
        }

        Object username = session.getAttribute(USERNAME_ATTRIBUTE);
        if (!(username instanceof String sessionUsername) || sessionUsername.isBlank()) {
            throw new UnauthenticatedSessionException();
        }
        return sessionUsername;
    }
}
