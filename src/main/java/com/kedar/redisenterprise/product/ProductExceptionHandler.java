package com.kedar.redisenterprise.product;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.net.URI;

@RestControllerAdvice(assignableTypes = ProductController.class)
public class ProductExceptionHandler {

    @ExceptionHandler(ProductNotFoundException.class)
    public ProblemDetail handleNotFound(ProductNotFoundException exception, HttpServletRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.NOT_FOUND,
                "No product exists with the requested identifier.");
        problem.setTitle("Product not found");
        problem.setInstance(URI.create(request.getRequestURI()));
        problem.setProperty("productId", exception.getProductId());
        return problem;
    }

    @ExceptionHandler(ProductSkuAlreadyExistsException.class)
    public ProblemDetail handleSkuConflict(ProductSkuAlreadyExistsException exception, HttpServletRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.CONFLICT,
                "A product already exists with the requested SKU.");
        problem.setTitle("Product SKU already exists");
        problem.setInstance(URI.create(request.getRequestURI()));
        problem.setProperty("sku", exception.getSku());
        return problem;
    }

    @ExceptionHandler(DataAccessException.class)
    public ProblemDetail handleDatabaseUnavailable(HttpServletRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.SERVICE_UNAVAILABLE,
                "The product database is temporarily unavailable.");
        problem.setTitle("Product database unavailable");
        problem.setInstance(URI.create(request.getRequestURI()));
        problem.setProperty("dependency", "postgresql");
        return problem;
    }
}
