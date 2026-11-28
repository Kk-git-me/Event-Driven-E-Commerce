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
                statusHistoryRepository,
                outboxRepository,
                streamService,
                objectMapper
        );

        orderId = UUID.randomUUID();
        order = new OrderEntity(orderId, UUID.randomUUID(), new BigDecimal("150.00"), OrderStatus.PENDING, "key-1");
        saga = new OrderSagaEntity(UUID.randomUUID(), order, "INVENTORY_PENDING", "{}");

        when(orderRepository.findById(orderId)).thenReturn(Optional.of(order));
        when(sagaRepository.findByOrderId(orderId)).thenReturn(Optional.of(saga));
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
}
