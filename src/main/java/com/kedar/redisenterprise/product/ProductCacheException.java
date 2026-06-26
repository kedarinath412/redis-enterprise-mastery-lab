package com.kedar.redisenterprise.product;

public class ProductCacheException extends RuntimeException {

    public enum Operation {
        READ,
        WRITE,
        EVICT
    }

    private final Operation operation;

    public ProductCacheException(Operation operation, String message, Throwable cause) {
        super(message, cause);
        this.operation = operation;
    }

    public Operation getOperation() {
        return operation;
    }
}
