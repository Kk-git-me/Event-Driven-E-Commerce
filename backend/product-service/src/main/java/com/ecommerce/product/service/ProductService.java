package com.ecommerce.product.service;

import com.ecommerce.observability.ObservabilityMdc;
import com.ecommerce.product.domain.CategoryEntity;
import com.ecommerce.product.domain.ProductEntity;
import com.ecommerce.product.domain.ProductStatus;
import com.ecommerce.product.repository.CategoryRepository;
import com.ecommerce.product.repository.ProductRepository;
import com.ecommerce.product.web.dto.CreateProductRequest;
import com.ecommerce.product.web.dto.ProductResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class ProductService {

    private static final Logger log = LoggerFactory.getLogger(ProductService.class);

    private final ProductRepository productRepository;
    private final CategoryRepository categoryRepository;
    private final S3ImageService s3ImageService;

    public ProductService(ProductRepository productRepository, CategoryRepository categoryRepository, S3ImageService s3ImageService) {
        this.productRepository = productRepository;
        this.categoryRepository = categoryRepository;
        this.s3ImageService = s3ImageService;
    }

    @Transactional
    public ProductResponse createProduct(UUID sellerId, CreateProductRequest request) {
        CategoryEntity category = categoryRepository.findById(request.getCategoryId())
                .orElseThrow(() -> new IllegalArgumentException("Category not found"));

        ProductEntity product = new ProductEntity(
                UUID.randomUUID(),
                sellerId,
                category,
                request.getName().trim(),
                request.getDescription(),
                request.getPrice(),
                ProductStatus.ACTIVE
        );

        ProductEntity saved = productRepository.save(product);
        try (ObservabilityMdc.Scope ignored = ObservabilityMdc.withFields(Map.of(
                ObservabilityMdc.EVENT_ACTION, "product.created",
                ObservabilityMdc.PRODUCT_ID, saved.getId().toString()))) {
            log.info("Product created: productId={} sellerId={} categoryId={}",
                    saved.getId(), sellerId, category.getId());
        }
        return ProductResponse.fromEntity(saved);
    }

    @Transactional
    @CacheEvict(value = "products", key = "#productId")
    public ProductResponse updateProduct(UUID sellerId, UUID productId, CreateProductRequest request) {
        ProductEntity product = productRepository.findById(productId)
                .orElseThrow(() -> new IllegalArgumentException("Product not found"));

        if (!product.getSellerId().equals(sellerId)) {
            throw new IllegalStateException("Only the owning seller can update this product");
        }

        CategoryEntity category = categoryRepository.findById(request.getCategoryId())
                .orElseThrow(() -> new IllegalArgumentException("Category not found"));

        product.setCategory(category);
        product.setName(request.getName().trim());
        product.setDescription(request.getDescription());
        product.setPrice(request.getPrice());

        ProductEntity saved = productRepository.save(product);
        try (ObservabilityMdc.Scope ignored = ObservabilityMdc.withFields(Map.of(
                ObservabilityMdc.EVENT_ACTION, "product.updated",
                ObservabilityMdc.PRODUCT_ID, saved.getId().toString()))) {
            log.info("Product updated: productId={} sellerId={}", saved.getId(), sellerId);
        }
        return ProductResponse.fromEntity(saved);
    }

    @Transactional
    @CacheEvict(value = "products", key = "#productId")
    public void deleteProduct(UUID sellerId, UUID productId) {
        ProductEntity product = productRepository.findById(productId)
                .orElseThrow(() -> new IllegalArgumentException("Product not found"));

        if (!product.getSellerId().equals(sellerId)) {
            throw new IllegalStateException("Only the owning seller can delete this product");
        }

        product.setStatus(ProductStatus.ARCHIVED);
        productRepository.save(product);
    }

    @Transactional(readOnly = true)
    @Cacheable(value = "products", key = "#productId", unless = "#result == null")
    public ProductResponse getProductById(UUID productId) {
        return productRepository.findById(productId)
                .filter(p -> p.getStatus() == ProductStatus.ACTIVE)
                .map(entity -> ProductResponse.fromEntity(entity,s3ImageService::generatePreSignedUrlForViewOrDownload))
                .orElseThrow(() -> new IllegalArgumentException("Product not found"));
    }

    @Transactional(readOnly = true)
    public Page<ProductResponse> listActiveProducts(Pageable pageable) {
        return productRepository.findByStatus(ProductStatus.ACTIVE, pageable)
        		.map(entity -> ProductResponse.fromEntity(entity,s3ImageService::generatePreSignedUrlForViewOrDownload));
    }

    @Transactional(readOnly = true)
    public Page<ProductResponse> listProductsByCategory(UUID categoryId, Pageable pageable) {
        return productRepository.findByCategoryIdAndStatus(categoryId, ProductStatus.ACTIVE, pageable)
                .map(ProductResponse::fromEntity);
    }

    @Transactional(readOnly = true)
    public List<ProductResponse> listSellerProducts(UUID sellerId) {
        return productRepository.findBySellerId(sellerId)
                .stream()
                .map(ProductResponse::fromEntity)
                .toList();
    }
}
