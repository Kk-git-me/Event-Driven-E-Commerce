package com.ecommerce.notification.service;

import com.ecommerce.notification.domain.*;
import com.ecommerce.notification.provider.NotificationChannelProvider;
import com.ecommerce.notification.repository.NotificationDeliveryAttemptRepository;
import com.ecommerce.notification.repository.NotificationRepository;
import com.ecommerce.observability.ObservabilityMdc;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class NotificationServiceImpl implements NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationServiceImpl.class);

    private final NotificationRepository notificationRepository;
    private final NotificationDeliveryAttemptRepository attemptRepository;
    private final List<NotificationChannelProvider> channelProviders;

    public NotificationServiceImpl(NotificationRepository notificationRepository,
                                   NotificationDeliveryAttemptRepository attemptRepository,
                                   List<NotificationChannelProvider> channelProviders) {
        this.notificationRepository = notificationRepository;
        this.attemptRepository = attemptRepository;
        this.channelProviders = channelProviders;
    }

    @Override
    @Transactional
    public NotificationEntity sendNotification(String recipient, NotificationChannel channel, String templateName,
                                                String subject, String content, UUID correlationId, UUID eventId) {
        UUID notificationId = UUID.randomUUID();
        NotificationEntity notification = new NotificationEntity(
                notificationId,
                recipient,
                channel,
                templateName,
                subject,
                content,
                NotificationStatus.PENDING,
                correlationId,
                eventId
        );
        notification = notificationRepository.saveAndFlush(notification);

        NotificationChannelProvider provider = channelProviders.stream()
                .filter(p -> p.supports(channel))
                .findFirst()
                .orElse(null);

        boolean delivered = false;
        String errorMessage = null;

        String maskedRecipient = ObservabilityMdc.maskEmail(recipient);
        if (provider != null) {
            try {
                delivered = provider.send(recipient, subject, content);
                if (delivered) {
                    try (ObservabilityMdc.Scope ignored = ObservabilityMdc.withAction("notification.sent")) {
                        log.info("Notification {} delivered via {} to {}", notificationId, channel, maskedRecipient);
                    }
                }
            } catch (Exception e) {
                try (ObservabilityMdc.Scope ignored = ObservabilityMdc.withAction("notification.failed")) {
                    log.error("Failed to deliver notification {} to {}", notificationId, maskedRecipient, e);
                    ObservabilityMdc.markExceptionLogged(e);
                }
                errorMessage = e.getMessage();
            }
        } else {
            errorMessage = "No channel provider configured for channel: " + channel;
            try (ObservabilityMdc.Scope ignored = ObservabilityMdc.withAction("notification.failed")) {
                log.error(errorMessage);
            }
        }

        NotificationDeliveryAttemptEntity attempt = new NotificationDeliveryAttemptEntity(
                UUID.randomUUID(),
                1,
                delivered ? NotificationStatus.SENT : NotificationStatus.FAILED,
                errorMessage
        );
        notification.addAttempt(attempt);

        notification.setStatus(delivered ? NotificationStatus.SENT : NotificationStatus.FAILED);
        if (delivered) {
            notification.setSentAt(Instant.now());
        }

        return notificationRepository.save(notification);
    }

    @Override
    @Transactional(readOnly = true)
    public List<NotificationEntity> getNotificationsForRecipient(String recipient) {
        return notificationRepository.findByRecipient(recipient);
    }
}
