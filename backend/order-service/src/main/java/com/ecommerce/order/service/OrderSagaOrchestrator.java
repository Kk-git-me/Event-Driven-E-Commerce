package com.ecommerce.order.service;

import com.ecommerce.events.*;
import com.ecommerce.order.domain.*;
import com.ecommerce.order.repository.*;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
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
    private final SellerFulfillmentRepository fulfillmentRepository;
    private final OrderStatusHistoryRepository statusHistoryRepository;
    private final OutboxEventRepository outboxRepository;
    private final OrderTrackingStreamService streamService;
    private final ObjectMapper objectMapper;

    public OrderSagaOrchestrator(OrderRepository orderRepository,
                                 OrderSagaRepository sagaRepository,
                                 SellerFulfillmentRepository fulfillmentRepository,
                                 OrderStatusHistoryRepository statusHistoryRepository,
                                 OutboxEventRepository outboxRepository,
                                 OrderTrackingStreamService streamService,
                                 ObjectMapper objectMapper) {
        this.orderRepository = orderRepository;
        this.sagaRepository = sagaRepository;
        this.fulfillmentRepository = fulfillmentRepository;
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
        log.warn("Saga: processing InventoryRejected for order: {}, reason: {}", orderId, event.reason());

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
        log.info("Order Saga completed and order confirmed: orderId={}", orderId);
        streamService.emitStatusUpdate(orderId, OrderStatus.CONFIRMED, "Payment completed; order confirmed");
    }

    /**
     * Step 2 Compensation: Payment failed -> Order status: CANCELLED, Saga: COMPENSATING.
     * Issue idempotent InventoryReleaseRequested event to free reserved stock.
     */
    @Transactional
    public void onPaymentFailed(PaymentFailedEvent event) {
        UUID orderId = event.orderId();
        log.warn("Saga compensating after PaymentFailed for order={}, reason={}", orderId, event.failureReason());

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

    /**
     * Step 3 Compensation: Refund completed after fulfillment rejection or cancellation.
     * Transitions all-rejected orders to REFUNDED / COMPENSATED while preserving active siblings on partial refunds.
     */
    @Transactional
    public void onRefundCompleted(RefundCompletedEvent event) {
        UUID orderId = event.orderId();
        log.info("Saga: processing RefundCompleted for order={}, fulfillmentId={}, refundId={}, amount={}",
                orderId, event.fulfillmentId(), event.refundId(), event.amount());

        OrderEntity order = orderRepository.findById(orderId).orElse(null);
        if (order == null) {
            log.warn("Order {} not found for RefundCompleted event", orderId);
            return;
        }

        List<SellerFulfillmentEntity> fulfillments = fulfillmentRepository.findByOrderId(orderId);
        boolean hasActiveFulfillment = fulfillments.stream()
                .anyMatch(f -> f.getStatus() != FulfillmentStatus.REJECTED
                        && f.getStatus() != FulfillmentStatus.CANCELLED);

        String amountText = formatAmount(event.amount(), event.currency());
        String providerSuffix = (event.providerRefundId() != null && !event.providerRefundId().isBlank())
                ? ", Provider Ref: " + event.providerRefundId()
                : "";
        String fulfillmentSuffix = event.fulfillmentId() != null
                ? " for fulfillment #" + shortId(event.fulfillmentId())
                : "";

        if (!hasActiveFulfillment) {
            if (order.getStatus() == OrderStatus.REFUNDED) {
                log.info("Order {} is already REFUNDED; skipping duplicate transition", orderId);
                return;
            }
            String previousStatus = order.getStatus().name();
            String detail = "Refund completed" + fulfillmentSuffix + " (" + amountText + providerSuffix + ")";

            order.setStatus(OrderStatus.REFUNDED);
            orderRepository.save(order);

            statusHistoryRepository.save(new OrderStatusHistoryEntity(
                    order,
                    previousStatus,
                    OrderStatus.REFUNDED.name(),
                    detail
            ));

            sagaRepository.findByOrderId(orderId).ifPresent(saga -> {
                saga.setCurrentState("COMPENSATED");
                sagaRepository.save(saga);
            });
            streamService.emitStatusUpdate(orderId, OrderStatus.REFUNDED, detail);
            return;
        }

        String currentStatus = order.getStatus().name();
        String detail = "Partial refund completed" + fulfillmentSuffix + " (" + amountText + providerSuffix + ")";
        statusHistoryRepository.save(new OrderStatusHistoryEntity(
                order,
                currentStatus,
                currentStatus,
                detail
        ));
        sagaRepository.findByOrderId(orderId).ifPresent(saga -> {
            if ("PARTIAL_COMPENSATING".equals(saga.getCurrentState())) {
                saga.setCurrentState("PARTIAL_COMPENSATED");
                sagaRepository.save(saga);
            }
        });
        streamService.emitStatusUpdate(orderId, order.getStatus(), detail);
    }

    /**
     * Step 3 Compensation Failure: Refund failed or timed out at payment provider.
     * Flags Saga as REFUND_FAILED without overwriting order status so reconciliation/retry can intervene.
     */
    @Transactional
    public void onRefundFailed(RefundFailedEvent event) {
        UUID orderId = event.orderId();
        String reason = (event.failureReason() != null && !event.failureReason().isBlank())
                ? event.failureReason()
                : "Unknown payment provider error";
        log.error("Saga refund failed for orderId={}, fulfillmentId={}, refundId={}, paymentId={}, amount={}, reason={}",
                orderId, event.fulfillmentId(), event.refundId(), event.paymentId(), event.amount(), reason);

        OrderEntity order = orderRepository.findById(orderId).orElse(null);
        if (order == null) {
            log.warn("Order {} not found for RefundFailed event", orderId);
            return;
        }

        String currentStatus = order.getStatus().name();
        String fulfillmentSuffix = event.fulfillmentId() != null
                ? " for fulfillment #" + shortId(event.fulfillmentId())
                : "";
        String detail = "Refund failed" + fulfillmentSuffix + ": " + reason;

        sagaRepository.findByOrderId(orderId).ifPresent(saga -> {
            saga.setCurrentState("REFUND_FAILED");
            sagaRepository.save(saga);
        });

        statusHistoryRepository.save(new OrderStatusHistoryEntity(
                order,
                currentStatus,
                currentStatus,
                detail
        ));
        streamService.emitStatusUpdate(orderId, order.getStatus(), detail);
    }

    private static String formatAmount(BigDecimal amount, String currency) {
        if (amount == null) {
            return "refund";
        }
        String code = (currency != null && !currency.isBlank()) ? currency : "USD";
        return amount + " " + code;
    }

    private static String shortId(UUID id) {
        return id.toString().substring(0, 8);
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
