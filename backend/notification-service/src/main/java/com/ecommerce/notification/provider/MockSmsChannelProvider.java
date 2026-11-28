package com.ecommerce.notification.provider;

import com.ecommerce.notification.domain.NotificationChannel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class MockSmsChannelProvider implements NotificationChannelProvider {

    private static final Logger log = LoggerFactory.getLogger(MockSmsChannelProvider.class);

    @Override
    public boolean supports(NotificationChannel channel) {
        return channel == NotificationChannel.SMS;
    }

    @Override
    public boolean send(String recipient, String subject, String content) {
        log.info("[SMS SINK] Delivered to: '{}' | Text: '{}'", recipient, content);
        return true;
    }
}
