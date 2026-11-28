package com.ecommerce.notification.repository;

import com.ecommerce.notification.domain.NotificationEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface NotificationRepository extends JpaRepository<NotificationEntity, UUID> {
    List<NotificationEntity> findByRecipient(String recipient);
    List<NotificationEntity> findByCorrelationId(UUID correlationId);
}
