package com.ecommerce.order.service;

import com.ecommerce.events.DomainEvent;
import com.ecommerce.events.FulfillmentAcceptedEvent;
import com.ecommerce.events.FulfillmentRejectedEvent;
import com.ecommerce.events.FulfillmentShippedEvent;
import com.ecommerce.events.RefundRequestedEvent;
import com.ecommerce.order.domain.FulfillmentItemEntity;
import com.ecommerce.order.domain.FulfillmentStatus;
import com.ecommerce.order.domain.OrderEntity;
import com.ecommerce.order.domain.OrderItemEntity;
import com.ecommerce.order.domain.OrderStatus;
import com.ecommerce.order.domain.OrderStatusHistoryEntity;
import com.ecommerce.order.domain.OutboxEventEntity;
import com.ecommerce.order.domain.SellerFulfillmentEntity;
import com.ecommerce.order.repository.OrderRepository;
import com.ecommerce.order.repository.OrderSagaRepository;
import com.ecommerce.order.repository.OrderStatusHistoryRepository;
import com.ecommerce.order.repository.OutboxEventRepository;
import com.ecommerce.order.repository.SellerFulfillmentRepository;
import com.ecommerce.order.web.dto.SellerFulfillmentResponse;
import com.ecommerce.order.web.dto.ShipFulfillmentRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class SellerFulfillmentService {

    private static final Logger log = LoggerFactory.getLogger(SellerFulfillmentService.class);

    private static final Set<OrderStatus> FULFILLABLE_ORDER_STATES = EnumSet.of(
            OrderStatus.CONFIRMED,
            OrderStatus.PROCESSING,
            OrderStatus.PARTIALLY_SHIPPED,
            OrderStatus.SHIPPED
    );

    private static final Set<FulfillmentStatus> REJECTABLE_FULFILLMENT_STATES = EnumSet.of(
            FulfillmentStatus.PENDING,
            FulfillmentStatus.PROCESSING
    );

    private static final Set<FulfillmentStatus> INACTIVE_FULFILLMENT_STATES = EnumSet.of(
            FulfillmentStatus.CANCELLED,
            FulfillmentStatus.REJECTED
    );

    private final SellerFulfillmentRepository fulfillmentRepository;
    private final OrderRepository orderRepository;
    private final OrderSagaRepository sagaRepository;
    private final OrderStatusHistoryRepository statusHistoryRepository;
    private final OutboxEventRepository outboxRepository;
    private final OrderTrackingStreamService streamService;
    private final ObjectMapper objectMapper;

    public SellerFulfillmentService(SellerFulfillmentRepository fulfillmentRepository,
                                    OrderRepository orderRepository,
                                    OrderSagaRepository sagaRepository,
                                    OrderStatusHistoryRepository statusHistoryRepository,
                                    OutboxEventRepository outboxRepository,
                                    OrderTrackingStreamService streamService,
                                    ObjectMapper objectMapper) {
        this.fulfillmentRepository = fulfillmentRepository;
        this.orderRepository = orderRepository;
        this.sagaRepository = sagaRepository;
        this.statusHistoryRepository = statusHistoryRepository;
        this.outboxRepository = outboxRepository;
        this.streamService = streamService;
        this.objectMapper = objectMapper;
    }

    @Transactional(readOnly = true)
    public List<SellerFulfillmentResponse> listSellerFulfillments(UUID sellerId) {
        return fulfillmentRepository.findBySellerIdOrderByCreatedAtDesc(sellerId)
                .stream()
                .map(SellerFulfillmentResponse::fromEntity)
                .toList();
    }

    @Transactional(readOnly = true)
    public SellerFulfillmentResponse getFulfillment(UUID sellerId, UUID fulfillmentId) {
        SellerFulfillmentEntity entity = loadOwnedFulfillment(sellerId, fulfillmentId);
        return SellerFulfillmentResponse.fromEntity(entity);
    }

    @Transactional
    public SellerFulfillmentResponse acceptFulfillment(UUID sellerId, UUID fulfillmentId) {
        SellerFulfillmentEntity fulfillment = loadOwnedFulfillment(sellerId, fulfillmentId);
        OrderEntity order = requireFulfillableOrder(fulfillment);

        if (fulfillment.getStatus() != FulfillmentStatus.PENDING) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Only PENDING fulfillments can be accepted (current: " + fulfillment.getStatus() + ")"
            );
        }

        fulfillment.setStatus(FulfillmentStatus.PROCESSING);
        fulfillmentRepository.save(fulfillment);

        updateOrderStatusIfNeeded(
                order,
                order.getStatus() == OrderStatus.CONFIRMED ? OrderStatus.PROCESSING : order.getStatus(),
                "Seller accepted fulfillment #" + shortId(fulfillment.getId())
        );

        FulfillmentAcceptedEvent event = new FulfillmentAcceptedEvent(
                UUID.randomUUID(),
                "FulfillmentAccepted",
                1,
                Instant.now(),
                "order",
                order.getId().toString(),
                order.getId(),
                null,
                fulfillment.getId(),
                order.getId(),
                sellerId
        );
        saveOutbox(event, order.getId().toString(), "order");

        return SellerFulfillmentResponse.fromEntity(fulfillment);
    }

    @Transactional
    public SellerFulfillmentResponse rejectFulfillment(UUID sellerId, UUID fulfillmentId, String rawReason) {
        SellerFulfillmentEntity fulfillment = loadOwnedFulfillment(sellerId, fulfillmentId);
        OrderEntity order = requireFulfillableOrder(fulfillment);

        if (!REJECTABLE_FULFILLMENT_STATES.contains(fulfillment.getStatus())) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Only PENDING or PROCESSING fulfillments can be rejected (current: " + fulfillment.getStatus() + ")"
            );
        }

        String reason = normalizeReason(rawReason);

        BigDecimal refundAmount = BigDecimal.ZERO;
        List<FulfillmentRejectedEvent.RejectedItem> rejectedItems = new ArrayList<>();
        for (FulfillmentItemEntity item : fulfillment.getItems()) {
            OrderItemEntity orderItem = item.getOrderItem();
            if (orderItem != null) {
                BigDecimal lineAmount = orderItem.getUnitPrice().multiply(BigDecimal.valueOf(item.getQuantity()));
                refundAmount = refundAmount.add(lineAmount);
                rejectedItems.add(new FulfillmentRejectedEvent.RejectedItem(orderItem.getProductId(), item.getQuantity()));
            }
        }

        fulfillment.setStatus(FulfillmentStatus.REJECTED);
        fulfillment.setRejectionReason(reason);
        fulfillment.setRejectedAt(Instant.now());
        fulfillmentRepository.save(fulfillment);

        List<SellerFulfillmentEntity> siblings = fulfillmentRepository.findByOrderId(order.getId());
        List<SellerFulfillmentEntity> activeSiblings = siblings.stream()
                .filter(f -> !f.getId().equals(fulfillment.getId()))
                .filter(f -> !isInactive(f))
                .toList();

        boolean allRejectedOrCancelled = activeSiblings.isEmpty();
        OrderStatus nextOrderStatus = allRejectedOrCancelled
                ? OrderStatus.REFUND_PENDING
                : resolveAggregateOrderStatus(activeSiblings, order.getStatus());

        String historyReason = allRejectedOrCancelled
                ? "Seller rejected fulfillment #" + shortId(fulfillment.getId()) + " (" + reason + "); refund requested"
                : "Seller rejected fulfillment #" + shortId(fulfillment.getId()) + " (" + reason + "); partial refund requested";
        updateOrderStatusIfNeeded(order, nextOrderStatus, historyReason);

        String nextSagaState = allRejectedOrCancelled ? "REFUND_PENDING" : "PARTIAL_COMPENSATING";
        sagaRepository.findByOrderId(order.getId()).ifPresent(saga -> {
            saga.setCurrentState(nextSagaState);
            sagaRepository.save(saga);
        });

        Instant now = Instant.now();
        UUID rejectedEventId = UUID.randomUUID();
        FulfillmentRejectedEvent rejectedEvent = new FulfillmentRejectedEvent(
                rejectedEventId,
                "FulfillmentRejected",
                1,
                now,
                "order",
                order.getId().toString(),
                order.getId(),
                null,
                fulfillment.getId(),
                order.getId(),
                order.getBuyerId(),
                sellerId,
                refundAmount,
                reason,
                List.copyOf(rejectedItems)
        );
        saveOutbox(rejectedEvent, order.getId().toString(), "order");

        if (refundAmount.compareTo(BigDecimal.ZERO) > 0) {
            RefundRequestedEvent refundRequest = new RefundRequestedEvent(
                    UUID.randomUUID(),
                    "RefundRequested",
                    1,
                    now,
                    "payment-request",
                    order.getId().toString(),
                    order.getId(),
                    rejectedEventId,
                    order.getId(),
                    order.getBuyerId(),
                    fulfillment.getId(),
                    refundAmount,
                    "USD",
                    "refund-" + fulfillment.getId(),
                    reason
            );
            saveOutbox(refundRequest, order.getId().toString(), "payment-request");
        }

        log.warn("Seller {} rejected fulfillment {} for order {}: refundAmount={} allInactive={}",
                sellerId, fulfillment.getId(), order.getId(), refundAmount, allRejectedOrCancelled);

        return SellerFulfillmentResponse.fromEntity(fulfillment);
    }

    @Transactional
    public SellerFulfillmentResponse shipFulfillment(UUID sellerId, UUID fulfillmentId, ShipFulfillmentRequest request) {
        SellerFulfillmentEntity fulfillment = loadOwnedFulfillment(sellerId, fulfillmentId);
        OrderEntity order = requireFulfillableOrder(fulfillment);

        if (fulfillment.getStatus() != FulfillmentStatus.PROCESSING) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Only PROCESSING fulfillments can be marked shipped (current: " + fulfillment.getStatus() + ")"
            );
        }

        String trackingNumber = request != null && request.trackingNumber() != null && !request.trackingNumber().isBlank()
                ? request.trackingNumber().trim()
                : "TRK-" + shortId(fulfillment.getId()).toUpperCase();
        String carrier = request != null && request.carrier() != null && !request.carrier().isBlank()
                ? request.carrier().trim()
                : "Standard Carrier";

        fulfillment.setStatus(FulfillmentStatus.SHIPPED);
        fulfillmentRepository.save(fulfillment);

        List<SellerFulfillmentEntity> siblings = fulfillmentRepository.findByOrderId(order.getId());
        boolean allShippedOrDelivered = siblings.stream()
                .filter(f -> !isInactive(f))
                .allMatch(f -> f.getId().equals(fulfillment.getId())
                        || f.getStatus() == FulfillmentStatus.SHIPPED
                        || f.getStatus() == FulfillmentStatus.DELIVERED);

        OrderStatus targetOrderStatus = allShippedOrDelivered ? OrderStatus.SHIPPED : OrderStatus.PARTIALLY_SHIPPED;
        updateOrderStatusIfNeeded(
                order,
                targetOrderStatus,
                "Fulfillment #" + shortId(fulfillment.getId()) + " shipped via " + carrier + " (Tracking: " + trackingNumber + ")"
        );

        FulfillmentShippedEvent event = new FulfillmentShippedEvent(
                UUID.randomUUID(),
                "FulfillmentShipped",
                1,
                Instant.now(),
                "order",
                order.getId().toString(),
                order.getId(),
                null,
                fulfillment.getId(),
                order.getId(),
                sellerId,
                trackingNumber,
                carrier
        );
        saveOutbox(event, order.getId().toString(), "order");

        return SellerFulfillmentResponse.fromEntity(fulfillment);
    }

    @Transactional
    public SellerFulfillmentResponse deliverFulfillment(UUID sellerId, UUID fulfillmentId) {
        SellerFulfillmentEntity fulfillment = loadOwnedFulfillment(sellerId, fulfillmentId);
        OrderEntity order = requireFulfillableOrder(fulfillment);

        if (fulfillment.getStatus() != FulfillmentStatus.SHIPPED) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Only SHIPPED fulfillments can be marked delivered (current: " + fulfillment.getStatus() + ")"
            );
        }

        fulfillment.setStatus(FulfillmentStatus.DELIVERED);
        fulfillmentRepository.save(fulfillment);

        List<SellerFulfillmentEntity> siblings = fulfillmentRepository.findByOrderId(order.getId());
        boolean allDelivered = siblings.stream()
                .filter(f -> !isInactive(f))
                .allMatch(f -> f.getId().equals(fulfillment.getId())
                        || f.getStatus() == FulfillmentStatus.DELIVERED);

        OrderStatus targetOrderStatus = allDelivered ? OrderStatus.DELIVERED : order.getStatus();
        updateOrderStatusIfNeeded(
                order,
                targetOrderStatus,
                "Fulfillment #" + shortId(fulfillment.getId()) + " marked delivered"
        );

        return SellerFulfillmentResponse.fromEntity(fulfillment);
    }

    private SellerFulfillmentEntity loadOwnedFulfillment(UUID sellerId, UUID fulfillmentId) {
        SellerFulfillmentEntity entity = fulfillmentRepository.findDetailedById(fulfillmentId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Fulfillment not found"));

        if (!entity.getSellerId().equals(sellerId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Fulfillment not found");
        }
        return entity;
    }

    private OrderEntity requireFulfillableOrder(SellerFulfillmentEntity fulfillment) {
        OrderEntity order = fulfillment.getOrder();
        if (order == null || !FULFILLABLE_ORDER_STATES.contains(order.getStatus())) {
            OrderStatus current = order != null ? order.getStatus() : OrderStatus.PENDING;
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Order must be confirmed after payment before seller fulfillment (current order status: " + current + ")"
            );
        }
        return order;
    }

    private void updateOrderStatusIfNeeded(OrderEntity order, OrderStatus nextStatus, String reason) {
        OrderStatus previous = order.getStatus();
        order.setStatus(nextStatus);
        orderRepository.save(order);

        statusHistoryRepository.save(new OrderStatusHistoryEntity(
                order,
                previous != null ? previous.name() : null,
                nextStatus.name(),
                reason
        ));
        streamService.emitStatusUpdate(order.getId(), nextStatus, reason);
    }

    private void saveOutbox(DomainEvent event, String aggregateId, String aggregateType) {
        try {
            OutboxEventEntity outbox = new OutboxEventEntity(
                    event.eventId(),
                    aggregateType,
                    aggregateId,
                    event.eventType(),
                    objectMapper.writeValueAsString(event)
            );
            outboxRepository.save(outbox);
        } catch (JacksonException e) {
            throw new IllegalStateException("Failed to serialize outbox event: " + event.eventType(), e);
        }
    }

    private static OrderStatus resolveAggregateOrderStatus(List<SellerFulfillmentEntity> activeSiblings, OrderStatus currentStatus) {
        boolean allDelivered = activeSiblings.stream().allMatch(f -> f.getStatus() == FulfillmentStatus.DELIVERED);
        if (allDelivered) {
            return OrderStatus.DELIVERED;
        }
        boolean allShippedOrDelivered = activeSiblings.stream()
                .allMatch(f -> f.getStatus() == FulfillmentStatus.SHIPPED || f.getStatus() == FulfillmentStatus.DELIVERED);
        if (allShippedOrDelivered) {
            return OrderStatus.SHIPPED;
        }
        boolean anyShippedOrDelivered = activeSiblings.stream()
                .anyMatch(f -> f.getStatus() == FulfillmentStatus.SHIPPED || f.getStatus() == FulfillmentStatus.DELIVERED);
        if (anyShippedOrDelivered) {
            return OrderStatus.PARTIALLY_SHIPPED;
        }
        boolean anyProcessing = activeSiblings.stream().anyMatch(f -> f.getStatus() == FulfillmentStatus.PROCESSING);
        if (anyProcessing) {
            return OrderStatus.PROCESSING;
        }
        return currentStatus;
    }

    private static boolean isInactive(SellerFulfillmentEntity fulfillment) {
        return INACTIVE_FULFILLMENT_STATES.contains(fulfillment.getStatus());
    }

    private static String normalizeReason(String rawReason) {
        return (rawReason != null && !rawReason.isBlank()) ? rawReason.trim() : "Rejected by seller";
    }

    private static String shortId(UUID id) {
        return id.toString().substring(0, 8);
    }
}
