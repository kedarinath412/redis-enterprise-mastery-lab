package com.kedar.redisenterprise.redisinfrastructure.demo;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.net.URI;

@RestControllerAdvice(assignableTypes = RedisDemoController.class)
public class RedisDemoExceptionHandler {

    @ExceptionHandler({RedisConnectionFailureException.class, QueryTimeoutException.class})
    public ProblemDetail handleRedisUnavailable(HttpServletRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.SERVICE_UNAVAILABLE,
                "The Redis demonstration is temporarily unavailable.");
        problem.setTitle("Redis unavailable");
        problem.setInstance(URI.create(request.getRequestURI()));
        problem.setProperty("dependency", "redis");
        return problem;
    }
}
