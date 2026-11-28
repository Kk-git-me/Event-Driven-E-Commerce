package com.ecommerce.inventory.repository;

import com.ecommerce.inventory.domain.InventoryReservationEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface InventoryReservationRepository extends JpaRepository<InventoryReservationEntity, UUID> {
    Optional<InventoryReservationEntity> findByOrderId(UUID orderId);
}
