package com.kedar.redisenterprise.redisinfrastructure.ratelimit;

public enum RateLimitAlgorithm {

    FIXED("fixed"),
    SLIDING("sliding"),
    TOKEN_BUCKET("token-bucket");

    private final String requestValue;

    RateLimitAlgorithm(String requestValue) {
        this.requestValue = requestValue;
    }

    public String requestValue() {
        return requestValue;
    }

    public static RateLimitAlgorithm fromRequestValue(String value) {
        for (RateLimitAlgorithm algorithm : values()) {
            if (algorithm.requestValue.equalsIgnoreCase(value)) {
                return algorithm;
            }
        }
        throw new UnsupportedRateLimitAlgorithmException(value);
    }
}
