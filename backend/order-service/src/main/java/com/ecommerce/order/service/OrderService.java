package com.ecommerce.order.service;

import com.ecommerce.events.OrderCreatedEvent;
import com.ecommerce.observability.ObservabilityMdc;
import com.ecommerce.order.domain.*;
import com.ecommerce.order.repository.*;
import com.ecommerce.order.web.dto.CreateOrderRequest;
import com.ecommerce.order.web.dto.OrderResponse;
import com.ecommerce.order.web.dto.OrderTrackingResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class OrderService {

    private static final Logger log = LoggerFactory.getLogger(OrderService.class);

    private final OrderRepository orderRepository;
    private final OrderItemRepository orderItemRepository;
    private final SellerFulfillmentRepository fulfillmentRepository;
    private final OrderSagaRepository sagaRepository;
    private final OrderStatusHistoryRepository statusHistoryRepository;
    private final OutboxEventRepository outboxEventRepository;
    private final ObjectMapper objectMapper;

    public OrderService(OrderRepository orderRepository,
                        OrderItemRepository orderItemRepository,
                        SellerFulfillmentRepository fulfillmentRepository,
                        OrderSagaRepository sagaRepository,
                        OrderStatusHistoryRepository statusHistoryRepository,
                        OutboxEventRepository outboxEventRepository,
                        ObjectMapper objectMapper) {
        this.orderRepository = orderRepository;
        this.orderItemRepository = orderItemRepository;
        this.fulfillmentRepository = fulfillmentRepository;
        this.sagaRepository = sagaRepository;
        this.statusHistoryRepository = statusHistoryRepository;
        this.outboxEventRepository = outboxEventRepository;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public OrderResponse createOrder(UUID buyerId, String idempotencyKey, CreateOrderRequest request) {
        // 1. Idempotency Check: if identical order exists, return it
        Optional<OrderEntity> existing = orderRepository.findByBuyerIdAndIdempotencyKey(buyerId, idempotencyKey);
        if (existing.isPresent()) {
            return OrderResponse.fromEntity(existing.get());
        }

        // 2. Calculate Total from trusted item snapshots
        BigDecimal total = BigDecimal.ZERO;
        for (CreateOrderRequest.OrderItemDto item : request.getItems()) {
            BigDecimal lineTotal = item.getUnitPrice().multiply(BigDecimal.valueOf(item.getQuantity()));
            total = total.add(lineTotal);
        }

        UUID orderId = UUID.randomUUID();
        OrderEntity order = new OrderEntity(orderId, buyerId, total, OrderStatus.PENDING, idempotencyKey);
        order = orderRepository.save(order);

        // 3. Create Order Items
        List<OrderItemEntity> orderItems = new ArrayList<>();
        List<OrderCreatedEvent.OrderItemPayload> eventItemPayloads = new ArrayList<>();

        for (CreateOrderRequest.OrderItemDto itemDto : request.getItems()) {
            OrderItemEntity itemEntity = new OrderItemEntity(
                    UUID.randomUUID(),
                    order,
                    itemDto.getSellerId(),
                    itemDto.getProductId(),
                    itemDto.getProductName(),
                    itemDto.getUnitPrice(),
                    itemDto.getQuantity()
            );
            orderItems.add(orderItemRepository.save(itemEntity));

            eventItemPayloads.add(new OrderCreatedEvent.OrderItemPayload(
                    itemDto.getProductId(),
                    itemDto.getSellerId(),
                    itemDto.getProductName(),
                    itemDto.getUnitPrice(),
                    itemDto.getQuantity()
            ));
        }
        order.setItems(orderItems);

        // 4. Split Multi-Seller Fulfillments
        Map<UUID, List<OrderItemEntity>> itemsBySeller = orderItems.stream()
                .collect(Collectors.groupingBy(OrderItemEntity::getSellerId));

        List<SellerFulfillmentEntity> fulfillments = new ArrayList<>();
        for (Map.Entry<UUID, List<OrderItemEntity>> entry : itemsBySeller.entrySet()) {
            SellerFulfillmentEntity fulfillment = new SellerFulfillmentEntity(
                    UUID.randomUUID(),
                    order,
                    entry.getKey(),
                    FulfillmentStatus.PENDING
            );
            List<FulfillmentItemEntity> fulfillmentItems = new ArrayList<>();
            for (OrderItemEntity orderItem : entry.getValue()) {
                fulfillmentItems.add(new FulfillmentItemEntity(
                        UUID.randomUUID(),
                        fulfillment,
                        orderItem,
                        orderItem.getQuantity()
                ));
            }
            fulfillment.setItems(fulfillmentItems);
            fulfillments.add(fulfillmentRepository.save(fulfillment));
        }
        order.setFulfillments(fulfillments);

        // 5. Persist Saga State
        OrderSagaEntity saga = new OrderSagaEntity(
                UUID.randomUUID(),
                order,
                "PENDING_INVENTORY_RESERVATION",
                null
        );
        sagaRepository.save(saga);

        // 6. Persist Order Status History
        OrderStatusHistoryEntity history = new OrderStatusHistoryEntity(
                UUID.randomUUID(),
                order,
                null,
                OrderStatus.PENDING.name(),
                "Order created by checkout request"
        );
        statusHistoryRepository.save(history);

        // 7. Write Outbox Row in the same local database transaction
        OrderCreatedEvent event = new OrderCreatedEvent(
                UUID.randomUUID(),
                "OrderCreated",
                1,
                Instant.now(),
                "order",
                orderId.toString(),
                UUID.randomUUID(),
                null,
                orderId,
                buyerId,
                total,
                "PENDING",
                eventItemPayloads
        );

        try {
            String payloadJson = objectMapper.writeValueAsString(event);
            OutboxEventEntity outboxEvent = new OutboxEventEntity(
                    event.eventId(),
                    "order",
                    orderId.toString(),
                    "OrderCreated",
                    payloadJson
            );
            outboxEventRepository.save(outboxEvent);
            try (ObservabilityMdc.Scope ignored = ObservabilityMdc.withFields(Map.of(
                    ObservabilityMdc.EVENT_ACTION, "order.created",
                    ObservabilityMdc.ORDER_ID, orderId.toString(),
                    ObservabilityMdc.EVENT_ID, event.eventId().toString()))) {
                log.info("Order created: orderId={} buyerId={} itemCount={} totalAmount={}",
                        orderId, buyerId, orderItems.size(), total);
            }
            try (ObservabilityMdc.Scope ignored = ObservabilityMdc.withFields(Map.of(
                    ObservabilityMdc.EVENT_ACTION, "order.saga.started",
                    ObservabilityMdc.ORDER_ID, orderId.toString()))) {
                log.info("Order Saga started: orderId={} state=PENDING_INVENTORY_RESERVATION", orderId);
            }
        } catch (JacksonException e) {
            throw new IllegalStateException("Failed to serialize OrderCreated event", e);
        }

        return OrderResponse.fromEntity(order);
    }

    @Transactional(readOnly = true)
    public List<OrderResponse> getBuyerOrders(UUID buyerId) {
        return orderRepository.findByBuyerIdOrderByCreatedAtDesc(buyerId)
                .stream()
                .map(OrderResponse::fromEntity)
                .toList();
    }

    @Transactional(readOnly = true)
    public OrderResponse getOrderById(UUID buyerId, UUID orderId) {
        OrderEntity order = orderRepository.findById(orderId)
                .orElseThrow(() -> new IllegalArgumentException("Order not found"));

        if (!order.getBuyerId().equals(buyerId)) {
            throw new IllegalStateException("Access denied: Not your order");
        }

        return OrderResponse.fromEntity(order);
    }

    @Transactional(readOnly = true)
    public OrderTrackingResponse getOrderTracking(UUID buyerId, UUID orderId) {
        OrderEntity order = orderRepository.findById(orderId)
                .orElseThrow(() -> new IllegalArgumentException("Order not found"));

        if (!order.getBuyerId().equals(buyerId)) {
            throw new IllegalStateException("Access denied: Not your order");
        }

        List<OrderStatusHistoryEntity> history = statusHistoryRepository.findByOrderIdOrderByCreatedAtAsc(orderId);
        List<OrderTrackingResponse.StatusTransition> timeline = history.stream()
                .map(h -> new OrderTrackingResponse.StatusTransition(
                        h.getFromStatus(),
                        h.getToStatus(),
                        h.getReason(),
                        h.getCreatedAt()
                ))
                .toList();

        return new OrderTrackingResponse(order.getId(), order.getStatus(), timeline);
    }
}
