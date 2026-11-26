package com.ecommerce.product.service;

import com.ecommerce.product.domain.CategoryEntity;
import com.ecommerce.product.domain.ProductEntity;
import com.ecommerce.product.domain.ProductStatus;
import com.ecommerce.product.repository.CategoryRepository;
import com.ecommerce.product.repository.ProductRepository;
import com.ecommerce.product.web.dto.CreateProductRequest;
import com.ecommerce.product.web.dto.ProductResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ProductServiceTest {

    @Mock
    private ProductRepository productRepository;

    @Mock
    private CategoryRepository categoryRepository;

    @InjectMocks
    private ProductService productService;

    private UUID sellerId;
    private UUID categoryId;
    private CategoryEntity category;

    @BeforeEach
    void setUp() {
        sellerId = UUID.randomUUID();
        categoryId = UUID.randomUUID();
        category = new CategoryEntity(categoryId, "Electronics", "electronics", "Gadgets");
    }

    @Test
    @DisplayName("Should create product successfully for seller")
    void shouldCreateProduct() {
        CreateProductRequest request = new CreateProductRequest(categoryId, "Laptop", "High-end laptop", new BigDecimal("1299.99"));

        when(categoryRepository.findById(categoryId)).thenReturn(Optional.of(category));
        when(productRepository.save(any(ProductEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        ProductResponse response = productService.createProduct(sellerId, request);

        assertNotNull(response);
        assertEquals("Laptop", response.getName());
        assertEquals(sellerId, response.getSellerId());
        assertEquals(new BigDecimal("1299.99"), response.getPrice());
        assertEquals(ProductStatus.ACTIVE, response.getStatus());
    }

    @Test
    @DisplayName("Should prevent non-owning seller from updating product")
    void shouldPreventNonOwnerUpdate() {
        UUID otherSellerId = UUID.randomUUID();
        UUID productId = UUID.randomUUID();
        ProductEntity existingProduct = new ProductEntity(productId, sellerId, category, "Laptop", "Desc", new BigDecimal("999.00"), ProductStatus.ACTIVE);

        when(productRepository.findById(productId)).thenReturn(Optional.of(existingProduct));

        CreateProductRequest updateReq = new CreateProductRequest(categoryId, "Hacked Laptop", "Desc", new BigDecimal("1.00"));

        assertThrows(IllegalStateException.class, () -> productService.updateProduct(otherSellerId, productId, updateReq));
    }
}
