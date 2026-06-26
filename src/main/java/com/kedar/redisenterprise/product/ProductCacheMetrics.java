package com.kedar.redisenterprise.product;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

@Component
public class ProductCacheMetrics {

    private static final String LOOKUP_METRIC = "product.cache.lookups";
    private static final String ERROR_METRIC = "product.cache.operation.errors";

    private final Counter hits;
    private final Counter misses;
    private final Counter readErrors;
    private final Counter invalidValues;
    private final Counter writeErrors;
    private final Counter evictionErrors;

    public ProductCacheMetrics(MeterRegistry meterRegistry) {
        hits = lookupCounter(meterRegistry, "hit");
        misses = lookupCounter(meterRegistry, "miss");
        readErrors = lookupCounter(meterRegistry, "error");
        invalidValues = lookupCounter(meterRegistry, "invalid");
        writeErrors = errorCounter(meterRegistry, "write");
        evictionErrors = errorCounter(meterRegistry, "evict");
    }

    public void recordHit() {
        hits.increment();
    }

    public void recordMiss() {
        misses.increment();
    }

    public void recordReadError() {
        readErrors.increment();
    }

    public void recordInvalidValue() {
        invalidValues.increment();
    }

    public void recordWriteError() {
        writeErrors.increment();
    }

    public void recordEvictionError() {
        evictionErrors.increment();
    }

    private static Counter lookupCounter(MeterRegistry registry, String outcome) {
        return Counter.builder(LOOKUP_METRIC)
                .description("Product-cache lookup outcomes")
                .tag("outcome", outcome)
                .register(registry);
    }

    private static Counter errorCounter(MeterRegistry registry, String operation) {
        return Counter.builder(ERROR_METRIC)
                .description("Product-cache operation errors")
                .tag("operation", operation)
                .register(registry);
    }
}
