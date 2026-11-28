package com.ecommerce.inventory.repository;

import com.ecommerce.inventory.domain.ReservationItemEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.UUID;

@Repository
public interface ReservationItemRepository extends JpaRepository<ReservationItemEntity, UUID> {
}
