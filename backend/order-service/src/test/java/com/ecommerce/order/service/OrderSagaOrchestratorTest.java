package com.ecommerce.order.service;

import com.ecommerce.events.*;
import com.ecommerce.order.domain.*;
import com.ecommerce.order.repository.*;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OrderSagaOrchestratorTest {

    @Mock
    private OrderRepository orderRepository;
    @Mock
    private OrderSagaRepository sagaRepository;
    @Mock
    private SellerFulfillmentRepository fulfillmentRepository;
    @Mock
    private OrderStatusHistoryRepository statusHistoryRepository;
    @Mock
    private OutboxEventRepository outboxRepository;

    private OrderSagaOrchestrator orchestrator;
    private UUID orderId;
    private OrderEntity order;
    private OrderSagaEntity saga;

    @BeforeEach
    void setUp() {
        ObjectMapper objectMapper = JsonMapper.builder().build();
        OrderTrackingStreamService streamService = new OrderTrackingStreamService();
        orchestrator = new OrderSagaOrchestrator(
                orderRepository,
                sagaRepository,
                fulfillmentRepository,
                statusHistoryRepository,
                outboxRepository,
                streamService,
                objectMapper
        );

        orderId = UUID.randomUUID();
        order = new OrderEntity(orderId, UUID.randomUUID(), new BigDecimal("150.00"), OrderStatus.PENDING, "key-1");
        saga = new OrderSagaEntity(UUID.randomUUID(), order, "INVENTORY_PENDING", "{}");

        when(orderRepository.findById(orderId)).thenReturn(Optional.of(order));
        lenient().when(sagaRepository.findByOrderId(orderId)).thenReturn(Optional.of(saga));
    }

    @Test
    @DisplayName("InventoryReserved should update order to INVENTORY_RESERVED, saga to PAYMENT_PENDING, and emit PaymentRequested")
    void testOnInventoryReserved() {
        InventoryReservedEvent event = new InventoryReservedEvent(
                UUID.randomUUID(),
                "InventoryReserved",
                1,
                Instant.now(),
                "Order",
                orderId.toString(),
                orderId,
                null,
                orderId,
                UUID.randomUUID(),
                List.of(new InventoryReservedEvent.ReservedItem(UUID.randomUUID(), 2))
        );

        orchestrator.onInventoryReserved(event);

        assertEquals(OrderStatus.INVENTORY_RESERVED, order.getStatus());
        assertEquals("PAYMENT_PENDING", saga.getCurrentState());
        verify(statusHistoryRepository).save(any(OrderStatusHistoryEntity.class));

        ArgumentCaptor<OutboxEventEntity> outboxCaptor = ArgumentCaptor.forClass(OutboxEventEntity.class);
        verify(outboxRepository).save(outboxCaptor.capture());
        assertEquals("PaymentRequested", outboxCaptor.getValue().getType());
        assertEquals(orderId.toString(), outboxCaptor.getValue().getAggregateid());
    }

    @Test
    @DisplayName("InventoryRejected should update order to REJECTED and saga to FAILED")
    void testOnInventoryRejected() {
        InventoryRejectedEvent event = new InventoryRejectedEvent(
                UUID.randomUUID(),
                "InventoryRejected",
                1,
                Instant.now(),
                "Order",
                orderId.toString(),
                orderId,
                null,
                orderId,
                "Insufficient stock",
                List.of(UUID.randomUUID())
        );

        orchestrator.onInventoryRejected(event);

        assertEquals(OrderStatus.REJECTED, order.getStatus());
        assertEquals("FAILED", saga.getCurrentState());
        verify(statusHistoryRepository).save(any(OrderStatusHistoryEntity.class));
        verify(outboxRepository, never()).save(any());
    }

    @Test
    @DisplayName("PaymentCompleted should update order to CONFIRMED, saga to COMPLETED, and emit OrderConfirmed")
    void testOnPaymentCompleted() {
        PaymentCompletedEvent event = new PaymentCompletedEvent(
                UUID.randomUUID(),
                "PaymentCompleted",
                1,
                Instant.now(),
                "Order",
                orderId.toString(),
                orderId,
                null,
                orderId,
                UUID.randomUUID(),
                "provider-ref-123",
                new BigDecimal("150.00")
        );

        orchestrator.onPaymentCompleted(event);

        assertEquals(OrderStatus.CONFIRMED, order.getStatus());
        assertEquals("COMPLETED", saga.getCurrentState());
        verify(statusHistoryRepository).save(any(OrderStatusHistoryEntity.class));

        ArgumentCaptor<OutboxEventEntity> outboxCaptor = ArgumentCaptor.forClass(OutboxEventEntity.class);
        verify(outboxRepository).save(outboxCaptor.capture());
        assertEquals("OrderConfirmed", outboxCaptor.getValue().getType());
    }

    @Test
    @DisplayName("PaymentFailed should compensate: cancel order, update saga to COMPENSATING, and emit InventoryReleaseRequested")
    void testOnPaymentFailedCompensates() {
        PaymentFailedEvent event = new PaymentFailedEvent(
                UUID.randomUUID(),
                "PaymentFailed",
                1,
                Instant.now(),
                "Order",
                orderId.toString(),
                orderId,
                null,
                orderId,
                UUID.randomUUID(),
                "Card declined"
        );

        orchestrator.onPaymentFailed(event);

        assertEquals(OrderStatus.CANCELLED, order.getStatus());
        assertEquals("COMPENSATING", saga.getCurrentState());
        verify(statusHistoryRepository).save(any(OrderStatusHistoryEntity.class));

        ArgumentCaptor<OutboxEventEntity> outboxCaptor = ArgumentCaptor.forClass(OutboxEventEntity.class);
        verify(outboxRepository).save(outboxCaptor.capture());
        assertEquals("InventoryReleaseRequested", outboxCaptor.getValue().getType());
    }

    @Test
    @DisplayName("RefundCompleted should transition all-rejected order to REFUNDED and saga to COMPENSATED")
    void testOnRefundCompletedAllRejectedTransitionsToRefunded() {
        UUID fulfillmentId = UUID.randomUUID();
        UUID refundId = UUID.randomUUID();
        UUID paymentId = UUID.randomUUID();

        order.setStatus(OrderStatus.REFUND_PENDING);
        saga.setCurrentState("REFUND_PENDING");
        SellerFulfillmentEntity rejected = new SellerFulfillmentEntity(
                fulfillmentId, order, UUID.randomUUID(), FulfillmentStatus.REJECTED);
        when(fulfillmentRepository.findByOrderId(orderId)).thenReturn(List.of(rejected));

        RefundCompletedEvent event = new RefundCompletedEvent(
                UUID.randomUUID(),
                "RefundCompleted",
                1,
                Instant.now(),
                "payment",
                orderId.toString(),
                orderId,
                UUID.randomUUID(),
                orderId,
                fulfillmentId,
                refundId,
                paymentId,
                "re_sb_12345",
                new BigDecimal("150.00"),
                "USD",
                "Out of stock"
        );

        orchestrator.onRefundCompleted(event);

        assertEquals(OrderStatus.REFUNDED, order.getStatus());
        assertEquals("COMPENSATED", saga.getCurrentState());
        verify(orderRepository).save(order);
        verify(sagaRepository).save(saga);

        ArgumentCaptor<OrderStatusHistoryEntity> historyCaptor = ArgumentCaptor.forClass(OrderStatusHistoryEntity.class);
        verify(statusHistoryRepository).save(historyCaptor.capture());
        assertEquals(OrderStatus.REFUND_PENDING.name(), historyCaptor.getValue().getFromStatus());
        assertEquals(OrderStatus.REFUNDED.name(), historyCaptor.getValue().getToStatus());
        assertTrue(historyCaptor.getValue().getReason().contains("re_sb_12345"));
    }

    @Test
    @DisplayName("RefundCompleted should preserve active order status when sibling fulfillments remain active")
    void testOnRefundCompletedPartialPreservesActiveSiblings() {
        UUID rejectedFulfillmentId = UUID.randomUUID();
        UUID activeFulfillmentId = UUID.randomUUID();

        order.setStatus(OrderStatus.PARTIALLY_SHIPPED);
        saga.setCurrentState("PARTIAL_COMPENSATING");
        SellerFulfillmentEntity rejected = new SellerFulfillmentEntity(
                rejectedFulfillmentId, order, UUID.randomUUID(), FulfillmentStatus.REJECTED);
        SellerFulfillmentEntity activeShipped = new SellerFulfillmentEntity(
                activeFulfillmentId, order, UUID.randomUUID(), FulfillmentStatus.SHIPPED);
        when(fulfillmentRepository.findByOrderId(orderId)).thenReturn(List.of(rejected, activeShipped));

        RefundCompletedEvent event = new RefundCompletedEvent(
                UUID.randomUUID(),
                "RefundCompleted",
                1,
                Instant.now(),
                "payment",
                orderId.toString(),
                orderId,
                UUID.randomUUID(),
                orderId,
                rejectedFulfillmentId,
                UUID.randomUUID(),
                UUID.randomUUID(),
                "re_sb_partial",
                new BigDecimal("50.00"),
                "USD",
                "Seller A rejected"
        );

        orchestrator.onRefundCompleted(event);

        assertEquals(OrderStatus.PARTIALLY_SHIPPED, order.getStatus());
        assertEquals("PARTIAL_COMPENSATED", saga.getCurrentState());
        verify(orderRepository, never()).save(any());
        verify(sagaRepository).save(saga);

        ArgumentCaptor<OrderStatusHistoryEntity> historyCaptor = ArgumentCaptor.forClass(OrderStatusHistoryEntity.class);
        verify(statusHistoryRepository).save(historyCaptor.capture());
        assertEquals(OrderStatus.PARTIALLY_SHIPPED.name(), historyCaptor.getValue().getFromStatus());
        assertEquals(OrderStatus.PARTIALLY_SHIPPED.name(), historyCaptor.getValue().getToStatus());
        assertTrue(historyCaptor.getValue().getReason().contains("Partial refund completed"));
    }

    @Test
    @DisplayName("RefundCompleted should be idempotent if order is already REFUNDED")
    void testOnRefundCompletedIdempotentWhenAlreadyRefunded() {
        order.setStatus(OrderStatus.REFUNDED);
        saga.setCurrentState("COMPENSATED");
        SellerFulfillmentEntity rejected = new SellerFulfillmentEntity(
                UUID.randomUUID(), order, UUID.randomUUID(), FulfillmentStatus.REJECTED);
        when(fulfillmentRepository.findByOrderId(orderId)).thenReturn(List.of(rejected));

        RefundCompletedEvent event = new RefundCompletedEvent(
                UUID.randomUUID(),
                "RefundCompleted",
                1,
                Instant.now(),
                "payment",
                orderId.toString(),
                orderId,
                null,
                orderId,
                rejected.getId(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                "re_sb_dup",
                new BigDecimal("150.00"),
                "USD",
                "Duplicate"
        );

        orchestrator.onRefundCompleted(event);

        verify(orderRepository, never()).save(any());
        verify(statusHistoryRepository, never()).save(any());
    }

    @Test
    @DisplayName("RefundFailed should update saga to REFUND_FAILED and keep order at REFUND_PENDING")
    void testOnRefundFailedFlagsSagaAndAppendsHistory() {
        UUID fulfillmentId = UUID.randomUUID();
        order.setStatus(OrderStatus.REFUND_PENDING);
        saga.setCurrentState("REFUND_PENDING");

        RefundFailedEvent event = new RefundFailedEvent(
                UUID.randomUUID(),
                "RefundFailed",
                1,
                Instant.now(),
                "payment",
                orderId.toString(),
                orderId,
                UUID.randomUUID(),
                orderId,
                fulfillmentId,
                UUID.randomUUID(),
                UUID.randomUUID(),
                new BigDecimal("150.00"),
                "Gateway timeout during refund"
        );

        orchestrator.onRefundFailed(event);

        assertEquals(OrderStatus.REFUND_PENDING, order.getStatus());
        assertEquals("REFUND_FAILED", saga.getCurrentState());
        verify(orderRepository, never()).save(any());
        verify(sagaRepository).save(saga);

        ArgumentCaptor<OrderStatusHistoryEntity> historyCaptor = ArgumentCaptor.forClass(OrderStatusHistoryEntity.class);
        verify(statusHistoryRepository).save(historyCaptor.capture());
        assertEquals(OrderStatus.REFUND_PENDING.name(), historyCaptor.getValue().getToStatus());
        assertTrue(historyCaptor.getValue().getReason().contains("Gateway timeout during refund"));
    }
}
