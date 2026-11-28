package com.ecommerce.order.repository;

import com.ecommerce.order.domain.SellerFulfillmentEntity;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface SellerFulfillmentRepository extends JpaRepository<SellerFulfillmentEntity, UUID> {

    @EntityGraph(attributePaths = {"order", "items", "items.orderItem"})
    List<SellerFulfillmentEntity> findBySellerIdOrderByCreatedAtDesc(UUID sellerId);

    @EntityGraph(attributePaths = {"order", "items", "items.orderItem"})
    @Query("SELECT f FROM SellerFulfillmentEntity f WHERE f.id = :id")
    Optional<SellerFulfillmentEntity> findDetailedById(@Param("id") UUID id);

    List<SellerFulfillmentEntity> findByOrderId(UUID orderId);
}
