package com.ecommerce.product.web.dto;

import com.ecommerce.product.domain.ProductEntity;
import com.ecommerce.product.domain.ProductImageEntity;
import com.ecommerce.product.domain.ProductStatus;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;

public class ProductResponse implements Serializable {

    private UUID id;
    private UUID sellerId;
    private UUID categoryId;
    private String categoryName;
    private String name;
    private String description;
    private BigDecimal price;
    private ProductStatus status;
    private List<String> imageKeys;
    private Instant createdAt;

    public ProductResponse() {
    }

    public ProductResponse(UUID id, UUID sellerId, UUID categoryId, String categoryName, String name,
                           String description, BigDecimal price, ProductStatus status, List<String> imageKeys, Instant createdAt) {
        this.id = id;
        this.sellerId = sellerId;
        this.categoryId = categoryId;
        this.categoryName = categoryName;
        this.name = name;
        this.description = description;
        this.price = price;
        this.status = status;
        this.imageKeys = imageKeys;
        this.createdAt = createdAt;
    }
    
    public static ProductResponse fromEntity(ProductEntity entity) {
    	return fromEntity(entity, Function.identity());
    }

    public static ProductResponse fromEntity(ProductEntity entity, Function<String, String> urlSigner) {
        List<String> images = entity.getImages() != null
                ? entity.getImages().stream().map(url -> urlSigner.apply(url.getS3Key())).toList()
                : List.of();

        return new ProductResponse(
                entity.getId(),
                entity.getSellerId(),
                entity.getCategory().getId(),
                entity.getCategory().getName(),
                entity.getName(),
                entity.getDescription(),
                entity.getPrice(),
                entity.getStatus(),
                images,
                entity.getCreatedAt()
        );
    }

    public UUID getId() {
        return id;
    }

    public UUID getSellerId() {
        return sellerId;
    }

    public UUID getCategoryId() {
        return categoryId;
    }

    public String getCategoryName() {
        return categoryName;
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    public BigDecimal getPrice() {
        return price;
    }

    public ProductStatus getStatus() {
        return status;
    }

    public List<String> getImageKeys() {
        return imageKeys;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
