package com.kedar.redisenterprise.auth;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.net.URI;

@RestControllerAdvice(assignableTypes = AuthController.class)
public class AuthExceptionHandler {

    @ExceptionHandler(UnauthenticatedSessionException.class)
    public ProblemDetail handleUnauthenticated(HttpServletRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.UNAUTHORIZED,
                "No authenticated session exists.");
        problem.setTitle("Unauthenticated");
        problem.setInstance(URI.create(request.getRequestURI()));
        return problem;
    }

    @ExceptionHandler(DataAccessException.class)
    public ProblemDetail handleSessionStoreUnavailable(HttpServletRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.SERVICE_UNAVAILABLE,
                "The session store is temporarily unavailable.");
        problem.setTitle("Session store unavailable");
        problem.setInstance(URI.create(request.getRequestURI()));
        problem.setProperty("dependency", "redis");
        return problem;
    }
}
