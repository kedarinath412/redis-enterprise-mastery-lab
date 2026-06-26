package com.kedar.redisenterprise.product;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ProductServiceTest {

    private static final UUID PRODUCT_ID =
            UUID.fromString("10000000-0000-0000-0000-000000000001");
    private static final Instant NOW = Instant.parse("2026-06-24T12:00:00Z");

    @Mock
    private ProductRepository productRepository;

    private ProductService productService;

    @BeforeEach
    void setUp() {
        productService = new ProductService(
                productRepository,
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void getByIdReturnsProductReadModel() {
        ProductEntity product = productEntityFixture();
        when(productRepository.findById(PRODUCT_ID)).thenReturn(Optional.of(product));

        ProductResponse result = productService.getById(PRODUCT_ID);

        assertThat(result.id()).isEqualTo(PRODUCT_ID);
        assertThat(result.sku()).isEqualTo("LAPTOP-PRO-16");
        assertThat(result.name()).isEqualTo("Professional Laptop 16");
        assertThat(result.price()).isEqualByComparingTo("2499.00");
    }

    @Test
    void getByIdThrowsWhenProductIsMissing() {
        when(productRepository.findById(PRODUCT_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> productService.getById(PRODUCT_ID))
                .isInstanceOf(ProductNotFoundException.class);
    }

    @Test
    void createRejectsDuplicateSkuBeforeInsert() {
        ProductCreateRequest request = createRequest();
        when(productRepository.findBySku(request.sku())).thenReturn(Optional.of(productEntityFixture()));

        assertThatThrownBy(() -> productService.create(request))
                .isInstanceOf(ProductSkuAlreadyExistsException.class)
                .satisfies(exception -> assertThat(((ProductSkuAlreadyExistsException) exception).getSku())
                        .isEqualTo(request.sku()));
    }

    @Test
    void updateChangesMutableFieldsOnly() {
        ProductEntity product = productEntityFixture();
        ProductUpdateRequest request = new ProductUpdateRequest(
                "Updated Laptop",
                "Updated description",
                new BigDecimal("1999.00"),
                false);
        when(productRepository.findById(PRODUCT_ID)).thenReturn(Optional.of(product));
        when(productRepository.saveAndFlush(product)).thenReturn(product);

        ProductResponse result = productService.update(PRODUCT_ID, request);

        assertThat(result.sku()).isEqualTo("LAPTOP-PRO-16");
        assertThat(result.name()).isEqualTo("Updated Laptop");
        assertThat(result.description()).isEqualTo("Updated description");
        assertThat(result.price()).isEqualByComparingTo("1999.00");
        assertThat(result.active()).isFalse();
        assertThat(result.updatedAt()).isEqualTo(NOW);
    }

    @Test
    void deleteRequiresExistingProduct() {
        ProductEntity product = productEntityFixture();
        when(productRepository.findById(PRODUCT_ID)).thenReturn(Optional.of(product));

        productService.delete(PRODUCT_ID);

        verify(productRepository).delete(product);
        verify(productRepository).flush();
    }

    private static ProductCreateRequest createRequest() {
        return new ProductCreateRequest(
                "LAPTOP-PRO-16",
                "Professional Laptop 16",
                "High-performance laptop for engineering workloads",
                new BigDecimal("2499.00"),
                true);
    }

    private static ProductEntity productEntityFixture() {
        return ProductEntity.create(
                PRODUCT_ID,
                "LAPTOP-PRO-16",
                "Professional Laptop 16",
                "High-performance laptop for engineering workloads",
                new BigDecimal("2499.00"),
                true,
                Instant.parse("2026-06-24T11:00:00Z"));
    }
}
