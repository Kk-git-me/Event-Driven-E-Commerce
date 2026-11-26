package com.ecommerce.order.repository;

import com.ecommerce.order.domain.SellerFulfillmentEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface SellerFulfillmentRepository extends JpaRepository<SellerFulfillmentEntity, UUID> {
    List<SellerFulfillmentEntity> findBySellerIdOrderByCreatedAtDesc(UUID sellerId);
    List<SellerFulfillmentEntity> findByOrderId(UUID orderId);
}
