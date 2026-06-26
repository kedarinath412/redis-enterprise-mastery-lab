package com.kedar.redisenterprise.product;

public class ProductSkuAlreadyExistsException extends RuntimeException {

    private final String sku;

    public ProductSkuAlreadyExistsException(String sku) {
        super("Product SKU already exists: " + sku);
        this.sku = sku;
    }

    public String getSku() {
        return sku;
    }
}
