package com.kedar.redisenterprise.order;

import com.kedar.redisenterprise.auth.UnauthenticatedSessionException;
import com.kedar.redisenterprise.redisinfrastructure.ratelimit.RateLimitExceededException;
import com.kedar.redisenterprise.redisinfrastructure.ratelimit.RateLimitResult;
import com.kedar.redisenterprise.redisinfrastructure.ratelimit.UnsupportedRateLimitAlgorithmException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.net.URI;

@RestControllerAdvice(assignableTypes = OrderController.class)
public class OrderExceptionHandler {

    @ExceptionHandler(UnauthenticatedSessionException.class)
    public ProblemDetail handleUnauthenticated(HttpServletRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.UNAUTHORIZED,
                "No authenticated session exists.");
        problem.setTitle("Unauthenticated");
        problem.setInstance(URI.create(request.getRequestURI()));
        return problem;
    }

    @ExceptionHandler(RateLimitExceededException.class)
    public ProblemDetail handleRateLimitExceeded(
            RateLimitExceededException exception,
            HttpServletRequest request) {
        RateLimitResult result = exception.getResult();
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.TOO_MANY_REQUESTS,
                "Too many order requests. Retry after the current rate-limit window resets.");
        problem.setTitle("Order rate limit exceeded");
        problem.setInstance(URI.create(request.getRequestURI()));
        problem.setProperty("algorithm", result.algorithm().requestValue());
        problem.setProperty("limit", result.limit());
        problem.setProperty("remaining", result.remaining());
        problem.setProperty("retryAfterSeconds", result.retryAfterSeconds());
        return problem;
    }

    @ExceptionHandler(UnsupportedRateLimitAlgorithmException.class)
    public ProblemDetail handleUnsupportedLimiter(
            UnsupportedRateLimitAlgorithmException exception,
            HttpServletRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.BAD_REQUEST,
                "The requested rate-limit algorithm is not supported.");
        problem.setTitle("Unsupported rate-limit algorithm");
        problem.setInstance(URI.create(request.getRequestURI()));
        problem.setProperty("algorithm", exception.getAlgorithm());
        return problem;
    }

    @ExceptionHandler(DataAccessException.class)
    public ProblemDetail handleRateLimitStoreUnavailable(HttpServletRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.SERVICE_UNAVAILABLE,
                "The order rate limiter is temporarily unavailable.");
        problem.setTitle("Rate limiter unavailable");
        problem.setInstance(URI.create(request.getRequestURI()));
        problem.setProperty("dependency", "redis");
        return problem;
    }
}
