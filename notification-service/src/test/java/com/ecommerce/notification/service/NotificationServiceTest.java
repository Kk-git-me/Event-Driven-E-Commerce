package com.ecommerce.notification.service;

import com.ecommerce.notification.domain.NotificationChannel;
import com.ecommerce.notification.domain.NotificationEntity;
import com.ecommerce.notification.domain.NotificationStatus;
import com.ecommerce.notification.provider.NotificationChannelProvider;
import com.ecommerce.notification.repository.NotificationDeliveryAttemptRepository;
import com.ecommerce.notification.repository.NotificationRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class NotificationServiceTest {

    @Mock
    private NotificationRepository notificationRepository;
    @Mock
    private NotificationDeliveryAttemptRepository attemptRepository;
    @Mock
    private NotificationChannelProvider emailProvider;

    private NotificationService notificationService;

    @BeforeEach
    void setUp() {
        when(emailProvider.supports(NotificationChannel.EMAIL)).thenReturn(true);
        notificationService = new NotificationServiceImpl(
                notificationRepository,
                attemptRepository,
                List.of(emailProvider)
        );
    }

    @Test
    @DisplayName("sendNotification should deliver successfully and record delivery attempt")
    void testSendNotificationSuccess() {
        when(emailProvider.send(anyString(), anyString(), anyString())).thenReturn(true);
        when(notificationRepository.saveAndFlush(any())).thenAnswer(i -> i.getArgument(0));
        when(notificationRepository.save(any())).thenAnswer(i -> i.getArgument(0));

        NotificationEntity result = notificationService.sendNotification(
                "buyer@example.com",
                NotificationChannel.EMAIL,
                "order_confirmed",
                "Order #123 Confirmed",
                "Your order has been confirmed.",
                UUID.randomUUID(),
                UUID.randomUUID()
        );

        assertEquals(NotificationStatus.SENT, result.getStatus());
        assertNotNull(result.getSentAt());
        assertEquals(1, result.getDeliveryAttempts().size());
        assertEquals(NotificationStatus.SENT, result.getDeliveryAttempts().get(0).getStatus());
    }

    @Test
    @DisplayName("sendNotification should handle provider failure gracefully without throwing exception")
    void testSendNotificationFailureGraceful() {
        when(emailProvider.send(anyString(), anyString(), anyString())).thenThrow(new RuntimeException("SMTP connection timeout"));
        when(notificationRepository.saveAndFlush(any())).thenAnswer(i -> i.getArgument(0));
        when(notificationRepository.save(any())).thenAnswer(i -> i.getArgument(0));

        NotificationEntity result = notificationService.sendNotification(
                "buyer@example.com",
                NotificationChannel.EMAIL,
                "order_confirmed",
                "Order #123 Confirmed",
                "Your order has been confirmed.",
                UUID.randomUUID(),
                UUID.randomUUID()
        );

        assertEquals(NotificationStatus.FAILED, result.getStatus());
        assertNull(result.getSentAt());
        assertEquals(1, result.getDeliveryAttempts().size());
        assertEquals(NotificationStatus.FAILED, result.getDeliveryAttempts().get(0).getStatus());
        assertTrue(result.getDeliveryAttempts().get(0).getErrorMessage().contains("SMTP connection timeout"));
    }
}
