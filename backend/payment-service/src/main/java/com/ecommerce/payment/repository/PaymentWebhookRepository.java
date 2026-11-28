package com.ecommerce.payment.repository;

import com.ecommerce.payment.domain.PaymentWebhookEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface PaymentWebhookRepository extends JpaRepository<PaymentWebhookEntity, UUID> {
    Optional<PaymentWebhookEntity> findByWebhookEventId(String webhookEventId);
}
