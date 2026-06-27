package com.kedar.redisenterprise.redisinfrastructure.ratelimit;

public class UnsupportedRateLimitAlgorithmException extends RuntimeException {

    private final String algorithm;

    public UnsupportedRateLimitAlgorithmException(String algorithm) {
        super("Unsupported rate-limit algorithm: " + algorithm);
        this.algorithm = algorithm;
    }

    public String getAlgorithm() {
        return algorithm;
    }
}
