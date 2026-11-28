package com.ecommerce.order.service;

import com.ecommerce.events.DomainEvent;
import com.ecommerce.events.FulfillmentAcceptedEvent;
import com.ecommerce.events.FulfillmentShippedEvent;
import com.ecommerce.order.domain.FulfillmentStatus;
import com.ecommerce.order.domain.OrderEntity;
import com.ecommerce.order.domain.OrderStatus;
import com.ecommerce.order.domain.OrderStatusHistoryEntity;
import com.ecommerce.order.domain.OutboxEventEntity;
import com.ecommerce.order.domain.SellerFulfillmentEntity;
import com.ecommerce.order.repository.OrderRepository;
import com.ecommerce.order.repository.OrderStatusHistoryRepository;
import com.ecommerce.order.repository.OutboxEventRepository;
import com.ecommerce.order.repository.SellerFulfillmentRepository;
import com.ecommerce.order.web.dto.SellerFulfillmentResponse;
import com.ecommerce.order.web.dto.ShipFulfillmentRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
public class SellerFulfillmentService {

    private static final Set<OrderStatus> FULFILLABLE_ORDER_STATES = EnumSet.of(
            OrderStatus.CONFIRMED,
            OrderStatus.PROCESSING,
            OrderStatus.PARTIALLY_SHIPPED,
            OrderStatus.SHIPPED
    );

    private final SellerFulfillmentRepository fulfillmentRepository;
    private final OrderRepository orderRepository;
    private final OrderStatusHistoryRepository statusHistoryRepository;
    private final OutboxEventRepository outboxRepository;
    private final OrderTrackingStreamService streamService;
    private final ObjectMapper objectMapper;

    public SellerFulfillmentService(SellerFulfillmentRepository fulfillmentRepository,
                                    OrderRepository orderRepository,
                                    OrderStatusHistoryRepository statusHistoryRepository,
                                    OutboxEventRepository outboxRepository,
                                    OrderTrackingStreamService streamService,
                                    ObjectMapper objectMapper) {
        this.fulfillmentRepository = fulfillmentRepository;
        this.orderRepository = orderRepository;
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
        saveOutbox(event, order.getId().toString());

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
                .filter(f -> f.getStatus() != FulfillmentStatus.CANCELLED)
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
        saveOutbox(event, order.getId().toString());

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
                .filter(f -> f.getStatus() != FulfillmentStatus.CANCELLED)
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

    private void saveOutbox(DomainEvent event, String aggregateId) {
        try {
            OutboxEventEntity outbox = new OutboxEventEntity(
                    event.eventId(),
                    "order",
                    aggregateId,
                    event.eventType(),
                    objectMapper.writeValueAsString(event)
            );
            outboxRepository.save(outbox);
        } catch (JacksonException e) {
            throw new IllegalStateException("Failed to serialize outbox event: " + event.eventType(), e);
        }
    }

    private static String shortId(UUID id) {
        return id.toString().substring(0, 8);
    }
}
