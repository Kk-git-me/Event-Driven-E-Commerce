package com.ecommerce.product.repository;

import com.ecommerce.product.domain.ProductEntity;
import com.ecommerce.product.domain.ProductStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface ProductRepository extends JpaRepository<ProductEntity, UUID> {
    Page<ProductEntity> findByStatus(ProductStatus status, Pageable pageable);
    Page<ProductEntity> findByCategoryIdAndStatus(UUID categoryId, ProductStatus status, Pageable pageable);
    List<ProductEntity> findBySellerId(UUID sellerId);
}
