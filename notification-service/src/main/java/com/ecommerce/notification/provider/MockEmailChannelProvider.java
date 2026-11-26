package com.ecommerce.notification.provider;

import com.ecommerce.notification.domain.NotificationChannel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class MockEmailChannelProvider implements NotificationChannelProvider {

    private static final Logger log = LoggerFactory.getLogger(MockEmailChannelProvider.class);

    @Override
    public boolean supports(NotificationChannel channel) {
        return channel == NotificationChannel.EMAIL;
    }

    @Override
    public boolean send(String recipient, String subject, String content) {
        log.info("[EMAIL SINK] Delivered to: '{}' | Subject: '{}' | Body length: {}", recipient, subject, content.length());
        return true;
    }
}
