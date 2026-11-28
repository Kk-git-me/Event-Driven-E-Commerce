package com.ecommerce.order.service;

import com.ecommerce.events.*;
import com.ecommerce.observability.ObservabilityMdc;
import com.ecommerce.order.domain.*;
import com.ecommerce.order.repository.*;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

/**
 * Order Saga Orchestrator:
 * Manages the distributed transaction lifecycle across Inventory and Payment services,
 * handling state transitions, compensation, and emitting corresponding outbox events.
 */
@Service
public class OrderSagaOrchestrator {

    private static final Logger log = LoggerFactory.getLogger(OrderSagaOrchestrator.class);

    private final OrderRepository orderRepository;
    private final OrderSagaRepository sagaRepository;
    private final OrderStatusHistoryRepository statusHistoryRepository;
    private final OutboxEventRepository outboxRepository;
    private final OrderTrackingStreamService streamService;
    private final ObjectMapper objectMapper;

    public OrderSagaOrchestrator(OrderRepository orderRepository,
                                 OrderSagaRepository sagaRepository,
                                 OrderStatusHistoryRepository statusHistoryRepository,
                                 OutboxEventRepository outboxRepository,
                                 OrderTrackingStreamService streamService,
                                 ObjectMapper objectMapper) {
        this.orderRepository = orderRepository;
        this.sagaRepository = sagaRepository;
        this.statusHistoryRepository = statusHistoryRepository;
        this.outboxRepository = outboxRepository;
        this.streamService = streamService;
        this.objectMapper = objectMapper;
    }

    /**
     * Step 1: Inventory is reserved -> Order status: INVENTORY_RESERVED, Saga: PAYMENT_PENDING.
     * Request payment via Outbox.
     */
    @Transactional
    public void onInventoryReserved(InventoryReservedEvent event) {
        UUID orderId = event.orderId();
        log.info("Saga: processing InventoryReserved for order: {}", orderId);

        OrderEntity order = orderRepository.findById(orderId).orElse(null);
        if (order == null) {
            log.warn("Order {} not found for inventory reserved event", orderId);
            return;
        }

        String previousStatus = order.getStatus().name();
        order.setStatus(OrderStatus.INVENTORY_RESERVED);
        orderRepository.save(order);

        statusHistoryRepository.save(new OrderStatusHistoryEntity(
                order,
                previousStatus,
                OrderStatus.INVENTORY_RESERVED.name(),
                "Inventory successfully reserved (Reservation ID: " + event.reservationId() + ")"
        ));

        sagaRepository.findByOrderId(orderId).ifPresent(saga -> {
            saga.setCurrentState("PAYMENT_PENDING");
            sagaRepository.save(saga);
        });

        // Emit PaymentRequestedEvent through Outbox
        PaymentRequestedEvent paymentRequest = new PaymentRequestedEvent(
                UUID.randomUUID(),
                "PaymentRequested",
                1,
                Instant.now(),
                "Order",
                orderId.toString(),
                event.correlationId() != null ? event.correlationId() : orderId,
                event.eventId(),
                orderId,
                UUID.randomUUID(),
                order.getTotalAmount(),
                "USD",
                "order-payment-" + orderId
        );
        saveOutbox(paymentRequest, orderId.toString(), "payment-request");
        streamService.emitStatusUpdate(orderId, OrderStatus.INVENTORY_RESERVED, "Inventory reserved; payment requested");
    }

    /**
     * Step 1 Compensation: Inventory rejected -> Order status: REJECTED, Saga: FAILED.
     */
    @Transactional
    public void onInventoryRejected(InventoryRejectedEvent event) {
        UUID orderId = event.orderId();
        try (ObservabilityMdc.Scope ignored = ObservabilityMdc.withFields(java.util.Map.of(
                ObservabilityMdc.EVENT_ACTION, "order.saga.failed",
                ObservabilityMdc.ORDER_ID, orderId.toString()))) {
            log.warn("Saga: processing InventoryRejected for order: {}, reason: {}", orderId, event.reason());
        }

        OrderEntity order = orderRepository.findById(orderId).orElse(null);
        if (order == null) {
            return;
        }

        String previousStatus = order.getStatus().name();
        order.setStatus(OrderStatus.REJECTED);
        orderRepository.save(order);

        statusHistoryRepository.save(new OrderStatusHistoryEntity(
                order,
                previousStatus,
                OrderStatus.REJECTED.name(),
                "Order rejected: " + event.reason()
        ));

        sagaRepository.findByOrderId(orderId).ifPresent(saga -> {
            saga.setCurrentState("FAILED");
            sagaRepository.save(saga);
        });
        streamService.emitStatusUpdate(orderId, OrderStatus.REJECTED, "Order rejected: " + event.reason());
    }

    /**
     * Step 2: Payment completed -> Order status: CONFIRMED, Saga: COMPLETED.
     * Emit OrderConfirmedEvent through Outbox.
     */
    @Transactional
    public void onPaymentCompleted(PaymentCompletedEvent event) {
        UUID orderId = event.orderId();
        log.info("Saga: processing PaymentCompleted for order: {}, amount: {}", orderId, event.amount());

        OrderEntity order = orderRepository.findById(orderId).orElse(null);
        if (order == null) {
            return;
        }

        String previousStatus = order.getStatus().name();
        order.setStatus(OrderStatus.CONFIRMED);
        orderRepository.save(order);

        statusHistoryRepository.save(new OrderStatusHistoryEntity(
                order,
                previousStatus,
                OrderStatus.CONFIRMED.name(),
                "Payment successfully completed (Provider Ref: " + event.providerReference() + ")"
        ));

        sagaRepository.findByOrderId(orderId).ifPresent(saga -> {
            saga.setCurrentState("COMPLETED");
            sagaRepository.save(saga);
        });

        OrderConfirmedEvent confirmedEvent = new OrderConfirmedEvent(
                UUID.randomUUID(),
                "OrderConfirmed",
                1,
                Instant.now(),
                "Order",
                orderId.toString(),
                event.correlationId() != null ? event.correlationId() : orderId,
                event.eventId(),
                orderId,
                order.getBuyerId(),
                Instant.now()
        );
        saveOutbox(confirmedEvent, orderId.toString(), "order");
        try (ObservabilityMdc.Scope ignored = ObservabilityMdc.withFields(java.util.Map.of(
                ObservabilityMdc.EVENT_ACTION, "order.saga.completed",
                ObservabilityMdc.ORDER_ID, orderId.toString()))) {
            log.info("Order Saga completed and order confirmed: orderId={}", orderId);
        }
        streamService.emitStatusUpdate(orderId, OrderStatus.CONFIRMED, "Payment completed; order confirmed");
    }

    /**
     * Step 2 Compensation: Payment failed -> Order status: CANCELLED, Saga: COMPENSATING.
     * Issue idempotent InventoryReleaseRequested event to free reserved stock.
     */
    @Transactional
    public void onPaymentFailed(PaymentFailedEvent event) {
        UUID orderId = event.orderId();
        try (ObservabilityMdc.Scope ignored = ObservabilityMdc.withFields(java.util.Map.of(
                ObservabilityMdc.EVENT_ACTION, "order.saga.compensating",
                ObservabilityMdc.ORDER_ID, orderId.toString()))) {
            log.warn("Saga compensating after PaymentFailed for order={}, reason={}", orderId, event.failureReason());
        }

        OrderEntity order = orderRepository.findById(orderId).orElse(null);
        if (order == null) {
            return;
        }

        String previousStatus = order.getStatus().name();
        order.setStatus(OrderStatus.CANCELLED);
        orderRepository.save(order);

        statusHistoryRepository.save(new OrderStatusHistoryEntity(
                order,
                previousStatus,
                OrderStatus.CANCELLED.name(),
                "Order cancelled due to payment failure: " + event.failureReason()
        ));

        sagaRepository.findByOrderId(orderId).ifPresent(saga -> {
            saga.setCurrentState("COMPENSATING");
            sagaRepository.save(saga);
        });

        // Compensation: Request Inventory Release
        InventoryReleaseRequestedEvent releaseRequest = new InventoryReleaseRequestedEvent(
                UUID.randomUUID(),
                "InventoryReleaseRequested",
                1,
                Instant.now(),
                "Order",
                orderId.toString(),
                event.correlationId() != null ? event.correlationId() : orderId,
                event.eventId(),
                orderId,
                "Payment failed: " + event.failureReason()
        );
        saveOutbox(releaseRequest, orderId.toString(), "order");
        streamService.emitStatusUpdate(orderId, OrderStatus.CANCELLED, "Order cancelled due to payment failure");
    }

    private void saveOutbox(DomainEvent event, String aggregateId, String aggregateType) {
        try {
            String payloadJson = objectMapper.writeValueAsString(event);
            OutboxEventEntity outbox = new OutboxEventEntity(
                    event.eventId(),
                    aggregateType,
                    aggregateId,
                    event.eventType(),
                    payloadJson
            );
            outboxRepository.save(outbox);
        } catch (JacksonException e) {
            throw new IllegalStateException("Failed to serialize outbox event: " + event.eventType(), e);
        }
    }
}
