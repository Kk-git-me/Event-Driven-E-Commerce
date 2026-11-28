package com.ecommerce.notification.consumer;

import com.ecommerce.events.OrderConfirmedEvent;
import com.ecommerce.events.OrderCreatedEvent;
import com.ecommerce.events.PaymentFailedEvent;
import com.ecommerce.observability.ObservabilityMdc;
import com.ecommerce.notification.domain.NotificationChannel;
import com.ecommerce.notification.domain.ProcessedEventEntity;
import com.ecommerce.notification.repository.ProcessedEventRepository;
import com.ecommerce.notification.service.NotificationService;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.UUID;

@Component
public class OrderNotificationEventListener {

    private static final Logger log = LoggerFactory.getLogger(OrderNotificationEventListener.class);
    private static final String HANDLER_NAME = "OrderNotificationHandler";

    private final NotificationService notificationService;
    private final ProcessedEventRepository processedEventRepository;
    private final ObjectMapper objectMapper;

    public OrderNotificationEventListener(NotificationService notificationService,
                                         ProcessedEventRepository processedEventRepository,
                                         ObjectMapper objectMapper) {
        this.notificationService = notificationService;
        this.processedEventRepository = processedEventRepository;
        this.objectMapper = objectMapper;
    }

    @KafkaListener(topics = {
            "${KAFKA_ORDER_TOPIC:commerce.outbox.order}",
            "${KAFKA_PAYMENT_TOPIC:commerce.outbox.payment}"
    }, groupId = "notification-service-group")
    public void onEvent(String messagePayload, Acknowledgment ack) {
        try {
            JsonNode root = objectMapper.readTree(messagePayload);
            if (root.isString()) {
                root = objectMapper.readTree(root.asString());
            }
            if (!root.hasNonNull("eventType") || !root.hasNonNull("eventId")) {
                if (ack != null) ack.acknowledge();
                return;
            }
            String eventType = root.get("eventType").asString();
            UUID eventId = UUID.fromString(root.get("eventId").asString());

            if (processedEventRepository.existsById(eventId)) {
                log.info("Event {} already processed by notification listener, skipping (idempotent)", eventId);
                if (ack != null) ack.acknowledge();
                return;
            }

            switch (eventType) {
                case "OrderCreated" -> {
                    OrderCreatedEvent event = objectMapper.treeToValue(root, OrderCreatedEvent.class);
                    notificationService.sendNotification(
                            "buyer-" + event.buyerId() + "@example.com",
                            NotificationChannel.EMAIL,
                            "order_placed_template",
                            "Order Placed #" + event.orderId(),
                            "Thank you! Your order #" + event.orderId() + " of $" + event.totalAmount() + " has been received.",
                            event.orderId(),
                            event.eventId()
                    );
                }
                case "OrderConfirmed" -> {
                    OrderConfirmedEvent event = objectMapper.treeToValue(root, OrderConfirmedEvent.class);
                    notificationService.sendNotification(
                            "buyer-" + event.buyerId() + "@example.com",
                            NotificationChannel.EMAIL,
                            "order_confirmed_template",
                            "Order Confirmed #" + event.orderId(),
                            "Great news! Your order #" + event.orderId() + " has been confirmed and is being prepared.",
                            event.orderId(),
                            event.eventId()
                    );
                }
                case "PaymentFailed" -> {
                    PaymentFailedEvent event = objectMapper.treeToValue(root, PaymentFailedEvent.class);
                    notificationService.sendNotification(
                            "order-owner-" + event.orderId() + "@example.com",
                            NotificationChannel.EMAIL,
                            "payment_failed_template",
                            "Payment Failed for Order #" + event.orderId(),
                            "Your payment for order #" + event.orderId() + " could not be processed: " + event.failureReason(),
                            event.orderId(),
                            event.eventId()
                    );
                }
                default -> log.debug("Notification service skipped unhandled event: {}", eventType);
            }

            processedEventRepository.save(new ProcessedEventEntity(eventId, HANDLER_NAME, Instant.now()));

            if (ack != null) {
                ack.acknowledge();
            }
        } catch (Exception e) {
            if (ObservabilityMdc.isLogPayloads()) {
                log.error("Error processing notification event payload={}", messagePayload, e);
            } else {
                log.error("Error processing notification event payloadLength={}",
                        messagePayload != null ? messagePayload.length() : 0, e);
            }
            ObservabilityMdc.markExceptionLogged(e);
            // Notice: notification failure must never crash or rollback orders!
            if (ack != null) {
                ack.acknowledge();
            }
        }
    }
}
