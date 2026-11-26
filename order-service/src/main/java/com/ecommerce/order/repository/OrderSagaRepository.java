package com.ecommerce.order.repository;

import com.ecommerce.order.domain.OrderSagaEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface OrderSagaRepository extends JpaRepository<OrderSagaEntity, UUID> {
    Optional<OrderSagaEntity> findByOrderId(UUID orderId);
}
