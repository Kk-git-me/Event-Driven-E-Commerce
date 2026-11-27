package com.ecommerce.notification.consumer;

import com.ecommerce.events.OrderConfirmedEvent;
import com.ecommerce.notification.domain.NotificationChannel;
import com.ecommerce.notification.domain.ProcessedEventEntity;
import com.ecommerce.notification.repository.ProcessedEventRepository;
import com.ecommerce.notification.service.NotificationService;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.support.Acknowledgment;

import java.time.Instant;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OrderNotificationEventListenerTest {

    @Mock
    private NotificationService notificationService;
    @Mock
    private ProcessedEventRepository processedEventRepository;
    @Mock
    private Acknowledgment ack;

    private OrderNotificationEventListener listener;
    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        objectMapper = JsonMapper.builder().build();
        listener = new OrderNotificationEventListener(notificationService, processedEventRepository, objectMapper);
    }

    @Test
    @DisplayName("Should process OrderConfirmed event and send email notification")
    void testProcessOrderConfirmedNotification() throws Exception {
        UUID eventId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        UUID buyerId = UUID.randomUUID();

        OrderConfirmedEvent event = new OrderConfirmedEvent(
                eventId,
                "OrderConfirmed",
                1,
                Instant.now(),
                "Order",
                orderId.toString(),
                orderId,
                null,
                orderId,
                buyerId,
                Instant.now()
        );

        String json = objectMapper.writeValueAsString(event);
        when(processedEventRepository.existsById(eventId)).thenReturn(false);

        listener.onEvent(json, ack);

        verify(notificationService).sendNotification(
                eq("buyer-" + buyerId + "@example.com"),
                eq(NotificationChannel.EMAIL),
                eq("order_confirmed_template"),
                contains("Order Confirmed"),
                contains("has been confirmed"),
                eq(orderId),
                eq(eventId)
        );
        verify(processedEventRepository).save(any(ProcessedEventEntity.class));
        verify(ack).acknowledge();
    }

    @Test
    @DisplayName("Should skip already processed event (idempotency deduplication)")
    void testSkipDuplicateEvent() throws Exception {
        UUID eventId = UUID.randomUUID();
        String json = "{\"eventId\":\"" + eventId + "\", \"eventType\":\"OrderConfirmed\"}";

        when(processedEventRepository.existsById(eventId)).thenReturn(true);

        listener.onEvent(json, ack);

        verify(notificationService, never()).sendNotification(any(), any(), any(), any(), any(), any(), any());
        verify(processedEventRepository, never()).save(any());
        verify(ack).acknowledge();
    }
}
