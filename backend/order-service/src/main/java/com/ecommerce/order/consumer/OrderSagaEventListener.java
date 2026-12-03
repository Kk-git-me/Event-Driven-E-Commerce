package com.ecommerce.order.consumer;

import com.ecommerce.events.*;
import com.ecommerce.order.domain.ProcessedEventEntity;
import com.ecommerce.order.repository.ProcessedEventRepository;
import com.ecommerce.order.service.OrderSagaOrchestrator;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

@Component
public class OrderSagaEventListener {

    private static final Logger log = LoggerFactory.getLogger(OrderSagaEventListener.class);

    private final OrderSagaOrchestrator sagaOrchestrator;
    private final ProcessedEventRepository processedEventRepository;
    private final ObjectMapper objectMapper;

    public OrderSagaEventListener(OrderSagaOrchestrator sagaOrchestrator,
                                  ProcessedEventRepository processedEventRepository,
                                  ObjectMapper objectMapper) {
        this.sagaOrchestrator = sagaOrchestrator;
        this.processedEventRepository = processedEventRepository;
        this.objectMapper = objectMapper;
    }

    @KafkaListener(topics = {
            "${KAFKA_INVENTORY_TOPIC:commerce.outbox.inventory}",
            "${KAFKA_PAYMENT_TOPIC:commerce.outbox.payment}"
    }, groupId = "order-service-saga-group")
    @Transactional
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
            String eventId = root.hasNonNull("eventId") ? root.get("eventId").asString() : null;

            if (eventId != null && processedEventRepository.existsByEventId(eventId)) {
                log.info("Saga event {} ({}) already processed; skipping (idempotent)", eventId, eventType);
                if (ack != null) ack.acknowledge();
                return;
            }

            boolean handled = true;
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
                case "RefundCompleted" -> {
                    RefundCompletedEvent event = objectMapper.treeToValue(root, RefundCompletedEvent.class);
                    sagaOrchestrator.onRefundCompleted(event);
                }
                case "RefundFailed" -> {
                    RefundFailedEvent event = objectMapper.treeToValue(root, RefundFailedEvent.class);
                    sagaOrchestrator.onRefundFailed(event);
                }
                default -> {
                    handled = false;
                    log.debug("Ignored unhandled saga event type: {}", eventType);
                }
            }

            if (handled && eventId != null) {
                processedEventRepository.save(new ProcessedEventEntity(UUID.randomUUID(), eventId, Instant.now()));
            }

            if (ack != null) {
                ack.acknowledge();
            }
        } catch (Exception e) {
            throw new RuntimeException("Error processing saga event", e);
        }
    }
}
