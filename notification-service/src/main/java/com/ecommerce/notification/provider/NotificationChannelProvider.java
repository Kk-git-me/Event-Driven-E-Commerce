package com.ecommerce.notification.provider;

import com.ecommerce.notification.domain.NotificationChannel;

public interface NotificationChannelProvider {
    boolean supports(NotificationChannel channel);
    boolean send(String recipient, String subject, String content);
}
