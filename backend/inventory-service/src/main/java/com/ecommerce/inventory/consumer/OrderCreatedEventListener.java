package com.ecommerce.inventory.consumer;

import com.ecommerce.events.InventoryReleaseRequestedEvent;
import com.ecommerce.events.OrderCreatedEvent;
import com.ecommerce.inventory.domain.ProcessedEventEntity;
import com.ecommerce.inventory.repository.ProcessedEventRepository;
import com.ecommerce.inventory.service.InventoryService;
import com.ecommerce.inventory.web.dto.ReservationItemRequest;
import com.ecommerce.observability.ObservabilityMdc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Component
public class OrderCreatedEventListener {

    private static final Logger log = LoggerFactory.getLogger(OrderCreatedEventListener.class);
    private static final String HANDLER_NAME = "OrderCreatedReservationHandler";

    private final InventoryService inventoryService;
    private final ProcessedEventRepository processedEventRepository;
    private final ObjectMapper objectMapper;

    public OrderCreatedEventListener(InventoryService inventoryService,
                                     ProcessedEventRepository processedEventRepository,
                                     ObjectMapper objectMapper) {
        this.inventoryService = inventoryService;
        this.processedEventRepository = processedEventRepository;
        this.objectMapper = objectMapper;
    }

    @KafkaListener(topics = "${KAFKA_ORDER_TOPIC:commerce.outbox.order}", groupId = "inventory-service-group")
    @Transactional
    public void onOrderCreated(String payloadJson, Acknowledgment ack) {
        try {
            JsonNode root = objectMapper.readTree(payloadJson);
            if (root.isString()) {
                root = objectMapper.readTree(root.asString());
            }

            if (!root.hasNonNull("eventId") || !root.hasNonNull("eventType")) {
                log.debug("Ignoring non-domain message on commerce.outbox.order (no eventId/eventType)");
                if (ack != null) ack.acknowledge();
                return;
            }

            String eventType = root.get("eventType").asString();
            UUID eventId = UUID.fromString(root.get("eventId").asString());

            // At-least-once Deduplication Check via processed_events table
            if (processedEventRepository.existsById(eventId)) {
                log.info("Event {} has already been processed by {}, skipping (idempotent)", eventId, HANDLER_NAME);
                if (ack != null) ack.acknowledge();
                return;
            }

            if ("OrderCreated".equals(eventType)) {
                OrderCreatedEvent event = objectMapper.treeToValue(root, OrderCreatedEvent.class);
                log.info("Processing OrderCreatedEvent for orderId: {}, items count: {}", event.orderId(), event.items().size());

                List<ReservationItemRequest> reservationItems = event.items().stream()
                        .map(item -> new ReservationItemRequest(item.productId(), item.quantity()))
                        .toList();

                inventoryService.reserveInventory(
                        event.orderId(),
                        event.correlationId(),
                        event.eventId(),
                        reservationItems
                );
                processedEventRepository.save(new ProcessedEventEntity(eventId, HANDLER_NAME, Instant.now()));
            } else if ("InventoryReleaseRequested".equals(eventType)) {
                InventoryReleaseRequestedEvent event = objectMapper.treeToValue(root, InventoryReleaseRequestedEvent.class);
                log.info("Processing InventoryReleaseRequestedEvent for orderId: {}", event.orderId());
                inventoryService.releaseInventory(
                        event.orderId(),
                        event.correlationId(),
                        event.eventId(),
                        event.reason()
                );
                processedEventRepository.save(new ProcessedEventEntity(eventId, HANDLER_NAME, Instant.now()));
            } else {
                log.debug("Inventory service ignoring order topic eventType={}", eventType);
            }

            if (ack != null) {
                ack.acknowledge();
            }
        } catch (Exception e) {
            if (ObservabilityMdc.isLogPayloads()) {
                log.error("Failed to process OrderCreated event payload={}", payloadJson, e);
            } else {
                log.error("Failed to process OrderCreated event payloadLength={}",
                        payloadJson != null ? payloadJson.length() : 0, e);
            }
            ObservabilityMdc.markExceptionLogged(e);
            throw new RuntimeException("Error processing OrderCreatedEvent, triggering retry/DLQ", e);
        }
    }
}
