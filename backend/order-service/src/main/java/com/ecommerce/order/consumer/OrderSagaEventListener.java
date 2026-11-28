package com.ecommerce.order.consumer;

import com.ecommerce.events.*;
import com.ecommerce.observability.ObservabilityMdc;
import com.ecommerce.order.service.OrderSagaOrchestrator;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
public class OrderSagaEventListener {

    private static final Logger log = LoggerFactory.getLogger(OrderSagaEventListener.class);

    private final OrderSagaOrchestrator sagaOrchestrator;
    private final ObjectMapper objectMapper;

    public OrderSagaEventListener(OrderSagaOrchestrator sagaOrchestrator, ObjectMapper objectMapper) {
        this.sagaOrchestrator = sagaOrchestrator;
        this.objectMapper = objectMapper;
    }

    @KafkaListener(topics = {
            "${KAFKA_INVENTORY_TOPIC:commerce.outbox.inventory}",
            "${KAFKA_PAYMENT_TOPIC:commerce.outbox.payment}"
    }, groupId = "order-service-saga-group")
    public void onSagaEvent(String messagePayload, Acknowledgment ack) {
        try {
            JsonNode root = objectMapper.readTree(messagePayload);
            if (root.isString()) {
                root = objectMapper.readTree(root.asString());
            }
            if (!root.hasNonNull("eventType")) {
                if (ack != null) ack.acknowledge();
                return;
            }
            String eventType = root.get("eventType").asString();

            switch (eventType) {
                case "InventoryReserved" -> {
                    InventoryReservedEvent event = objectMapper.treeToValue(root, InventoryReservedEvent.class);
                    sagaOrchestrator.onInventoryReserved(event);
                }
                case "InventoryRejected" -> {
                    InventoryRejectedEvent event = objectMapper.treeToValue(root, InventoryRejectedEvent.class);
                    sagaOrchestrator.onInventoryRejected(event);
                }
                case "PaymentCompleted" -> {
                    PaymentCompletedEvent event = objectMapper.treeToValue(root, PaymentCompletedEvent.class);
                    sagaOrchestrator.onPaymentCompleted(event);
                }
                case "PaymentFailed" -> {
                    PaymentFailedEvent event = objectMapper.treeToValue(root, PaymentFailedEvent.class);
                    sagaOrchestrator.onPaymentFailed(event);
                }
                default -> log.debug("Ignored unhandled saga event type: {}", eventType);
            }

            if (ack != null) {
                ack.acknowledge();
            }
        } catch (Exception e) {
            if (ObservabilityMdc.isLogPayloads()) {
                log.error("Failed to process saga event payload={}", messagePayload, e);
            } else {
                log.error("Failed to process saga event payload length={}",
                        messagePayload != null ? messagePayload.length() : 0, e);
            }
            ObservabilityMdc.markExceptionLogged(e);
            throw new RuntimeException("Error processing saga event", e);
        }
    }
}
