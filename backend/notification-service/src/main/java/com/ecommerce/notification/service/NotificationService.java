package com.ecommerce.notification.service;

import com.ecommerce.notification.domain.NotificationChannel;
import com.ecommerce.notification.domain.NotificationEntity;

import java.util.List;
import java.util.UUID;

public interface NotificationService {

    NotificationEntity sendNotification(String recipient, NotificationChannel channel, String templateName,
                                        String subject, String content, UUID correlationId, UUID eventId);

    List<NotificationEntity> getNotificationsForRecipient(String recipient);
}
