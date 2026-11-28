package com.ecommerce.inventory.service;

import com.ecommerce.events.DomainEvent;
import com.ecommerce.events.InventoryRejectedEvent;
import com.ecommerce.events.InventoryReleaseRequestedEvent;
import com.ecommerce.events.InventoryReleasedEvent;
import com.ecommerce.events.InventoryReservedEvent;
import com.ecommerce.inventory.domain.*;
import com.ecommerce.observability.ObservabilityMdc;
import com.ecommerce.inventory.repository.*;
import com.ecommerce.inventory.web.dto.AdjustStockRequest;
import com.ecommerce.inventory.web.dto.InventoryResponse;
import com.ecommerce.inventory.web.dto.ReservationItemRequest;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.*;

@Service
public class InventoryServiceImpl implements InventoryService {

    private static final Logger log = LoggerFactory.getLogger(InventoryServiceImpl.class);

    private final InventoryRepository inventoryRepository;
    private final InventoryReservationRepository reservationRepository;
    private final ReservationItemRepository reservationItemRepository;
    private final OutboxEventRepository outboxRepository;
    private final ObjectMapper objectMapper;

    public InventoryServiceImpl(InventoryRepository inventoryRepository,
                               InventoryReservationRepository reservationRepository,
                               ReservationItemRepository reservationItemRepository,
                               OutboxEventRepository outboxRepository,
                               ObjectMapper objectMapper) {
        this.inventoryRepository = inventoryRepository;
        this.reservationRepository = reservationRepository;
        this.reservationItemRepository = reservationItemRepository;
        this.outboxRepository = outboxRepository;
        this.objectMapper = objectMapper;
    }

    @Override
    @Transactional
    public InventoryResponse adjustStock(AdjustStockRequest request) {
        Instant now = Instant.now();
        InventoryEntity inventory = inventoryRepository.findByProductId(request.productId())
                .orElseGet(() -> new InventoryEntity(
                        UUID.randomUUID(),
                        request.productId(),
                        0,
                        0,
                        now
                ));

        int newQuantity = inventory.getAvailableQuantity() + request.quantity();
        if (newQuantity < 0) {
            throw new IllegalArgumentException("Available quantity cannot be negative: " + newQuantity);
        }

        inventory.setAvailableQuantity(newQuantity);
        inventory.setUpdatedAt(now);
        InventoryEntity saved = inventoryRepository.save(inventory);

        return new InventoryResponse(
                saved.getId(),
                saved.getProductId(),
                saved.getAvailableQuantity(),
                saved.getReservedQuantity(),
                saved.getUpdatedAt()
        );
    }

    @Override
    @Transactional(readOnly = true)
    public InventoryResponse getStock(UUID productId) {
        return inventoryRepository.findByProductId(productId)
                .map(inv -> new InventoryResponse(
                        inv.getId(),
                        inv.getProductId(),
                        inv.getAvailableQuantity(),
                        inv.getReservedQuantity(),
                        inv.getUpdatedAt()
                ))
                .orElseThrow(() -> new NoSuchElementException("Inventory not found for product: " + productId));
    }

    @Override
    @Transactional
    public boolean reserveInventory(UUID orderId, UUID correlationId, UUID causationId, List<ReservationItemRequest> items) {
        // Idempotency check: if reservation already exists for this order
        Optional<InventoryReservationEntity> existing = reservationRepository.findByOrderId(orderId);
        if (existing.isPresent()) {
            log.info("Reservation already exists for order {}, status: {}", orderId, existing.get().getStatus());
            return existing.get().getStatus() == ReservationStatus.CONFIRMED;
        }

        Instant now = Instant.now();

        // 1. Sort items deterministically by Product ID to eliminate deadlock risk
        List<ReservationItemRequest> sortedItems = items.stream()
                .sorted(Comparator.comparing(ReservationItemRequest::productId))
                .toList();

        List<ReservationItemRequest> successfullyReserved = new ArrayList<>();
        List<UUID> failedProductIds = new ArrayList<>();

        for (ReservationItemRequest item : sortedItems) {
            int updated = inventoryRepository.atomicReserve(item.productId(), item.quantity(), now);
            if (updated > 0) {
                successfullyReserved.add(item);
            } else {
                failedProductIds.add(item.productId());
            }
        }

        if (!failedProductIds.isEmpty()) {
            // Compensate/revert any partial reservations performed so far
            for (ReservationItemRequest item : successfullyReserved) {
                inventoryRepository.atomicRelease(item.productId(), item.quantity(), now);
            }

            // Save rejected reservation record
            InventoryReservationEntity rejection = new InventoryReservationEntity(
                    UUID.randomUUID(),
                    orderId,
                    ReservationStatus.REJECTED,
                    now,
                    now
            );
            reservationRepository.save(rejection);

            // Publish InventoryRejectedEvent through Outbox
            InventoryRejectedEvent rejectedEvent = new InventoryRejectedEvent(
                    UUID.randomUUID(),
                    "InventoryRejected",
                    1,
                    now,
                    "Order",
                    orderId.toString(),
                    correlationId != null ? correlationId : orderId,
                    causationId,
                    orderId,
                    "Insufficient inventory for product(s): " + failedProductIds,
                    failedProductIds
            );
            saveOutbox(rejectedEvent, orderId.toString(), "inventory");
            try (ObservabilityMdc.Scope ignored = ObservabilityMdc.withFields(Map.of(
                    ObservabilityMdc.EVENT_ACTION, "inventory.reservation.failed",
                    ObservabilityMdc.ORDER_ID, orderId.toString()))) {
                log.warn("Inventory reservation failed for order {}: products {} unavailable", orderId, failedProductIds);
            }
            return false;
        }

        // All items reserved successfully: create reservation record
        UUID reservationId = UUID.randomUUID();
        InventoryReservationEntity reservation = new InventoryReservationEntity(
                reservationId,
                orderId,
                ReservationStatus.CONFIRMED,
                now,
                now.plus(Duration.ofMinutes(15)) // 15-minute reservation window
        );

        for (ReservationItemRequest item : sortedItems) {
            ReservationItemEntity itemEntity = new ReservationItemEntity(
                    UUID.randomUUID(),
                    item.productId(),
                    item.quantity()
            );
            reservation.addItem(itemEntity);
        }
        reservationRepository.save(reservation);

        // Publish InventoryReservedEvent through Outbox
        List<InventoryReservedEvent.ReservedItem> reservedPayload = sortedItems.stream()
                .map(i -> new InventoryReservedEvent.ReservedItem(i.productId(), i.quantity()))
                .toList();

        InventoryReservedEvent reservedEvent = new InventoryReservedEvent(
                UUID.randomUUID(),
                "InventoryReserved",
                1,
                now,
                "Order",
                orderId.toString(),
                correlationId != null ? correlationId : orderId,
                causationId,
                orderId,
                reservationId,
                reservedPayload
        );
        saveOutbox(reservedEvent, orderId.toString(), "inventory");
        try (ObservabilityMdc.Scope ignored = ObservabilityMdc.withFields(Map.of(
                ObservabilityMdc.EVENT_ACTION, "inventory.reservation.succeeded",
                ObservabilityMdc.ORDER_ID, orderId.toString()))) {
            log.info("Inventory successfully reserved for order {}, reservation {}", orderId, reservationId);
        }
        return true;
    }

    @Override
    @Transactional
    public boolean releaseInventory(UUID orderId, UUID correlationId, UUID causationId, String reason) {
        Optional<InventoryReservationEntity> optReservation = reservationRepository.findByOrderId(orderId);
        if (optReservation.isEmpty()) {
            log.warn("No reservation found to release for order {}", orderId);
            return false;
        }

        InventoryReservationEntity reservation = optReservation.get();
        if (reservation.getStatus() == ReservationStatus.RELEASED) {
            log.info("Reservation for order {} is already released (idempotent)", orderId);
            return true;
        }

        Instant now = Instant.now();
        // Sort items deterministically
        List<ReservationItemEntity> sortedItems = reservation.getItems().stream()
                .sorted(Comparator.comparing(ReservationItemEntity::getProductId))
                .toList();

        for (ReservationItemEntity item : sortedItems) {
            inventoryRepository.atomicRelease(item.getProductId(), item.getQuantity(), now);
        }

        reservation.setStatus(ReservationStatus.RELEASED);
        reservationRepository.save(reservation);

        // Publish InventoryReleasedEvent through Outbox
        InventoryReleasedEvent releasedEvent = new InventoryReleasedEvent(
                UUID.randomUUID(),
                "InventoryReleased",
                1,
                now,
                "Order",
                orderId.toString(),
                correlationId != null ? correlationId : orderId,
                causationId,
                orderId,
                reservation.getId()
        );
        saveOutbox(releasedEvent, orderId.toString(), "inventory");
        log.info("Inventory released for order {}, reason: {}", orderId, reason);
        return true;
    }

    private void saveOutbox(DomainEvent event, String aggregateId, String aggregateType) {
        try {
            String payloadJson = objectMapper.writeValueAsString(event);
            OutboxEventEntity outbox = new OutboxEventEntity(
                    event.eventId(),
                    aggregateType,
                    aggregateId,
                    event.eventType(),
                    payloadJson,
                    Instant.now()
            );
            outboxRepository.save(outbox);
        } catch (JacksonException e) {
            throw new IllegalStateException("Failed to serialize outbox event: " + event.eventType(), e);
        }
    }
}
