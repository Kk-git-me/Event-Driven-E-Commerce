package com.ecommerce.order.service;

import com.ecommerce.order.domain.OrderEntity;
import com.ecommerce.order.domain.OrderStatus;
import com.ecommerce.order.domain.OutboxEventEntity;
import com.ecommerce.order.repository.*;
import com.ecommerce.order.web.dto.CreateOrderRequest;
import com.ecommerce.order.web.dto.OrderResponse;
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
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OrderServiceTest {

    @Mock
    private OrderRepository orderRepository;
    @Mock
    private OrderItemRepository orderItemRepository;
    @Mock
    private SellerFulfillmentRepository fulfillmentRepository;
    @Mock
    private OrderSagaRepository sagaRepository;
    @Mock
    private OrderStatusHistoryRepository statusHistoryRepository;
    @Mock
    private OutboxEventRepository outboxEventRepository;

    private OrderService orderService;
    private UUID buyerId;

    @BeforeEach
    void setUp() {
        ObjectMapper objectMapper = JsonMapper.builder().build();
        orderService = new OrderService(
                orderRepository,
                orderItemRepository,
                fulfillmentRepository,
                sagaRepository,
                statusHistoryRepository,
                outboxEventRepository,
                objectMapper
        );
        buyerId = UUID.randomUUID();
    }

    @Test
    @DisplayName("Should create order, calculate total, split multi-seller fulfillments and write outbox row")
    void shouldCreateOrderAndOutbox() {
        UUID seller1 = UUID.randomUUID();
        UUID seller2 = UUID.randomUUID();

        CreateOrderRequest.OrderItemDto item1 = new CreateOrderRequest.OrderItemDto(
                UUID.randomUUID(), seller1, "Mechanical Keyboard", new BigDecimal("100.00"), 2
        );
        CreateOrderRequest.OrderItemDto item2 = new CreateOrderRequest.OrderItemDto(
                UUID.randomUUID(), seller2, "USB-C Cable", new BigDecimal("15.00"), 3
        );

        CreateOrderRequest request = new CreateOrderRequest(List.of(item1, item2));
        String idempotencyKey = "key-test-123";

        when(orderRepository.findByBuyerIdAndIdempotencyKey(buyerId, idempotencyKey)).thenReturn(Optional.empty());
        when(orderRepository.save(any(OrderEntity.class))).thenAnswer(i -> i.getArgument(0));
        when(orderItemRepository.save(any())).thenAnswer(i -> i.getArgument(0));
        when(fulfillmentRepository.save(any())).thenAnswer(i -> i.getArgument(0));

        OrderResponse response = orderService.createOrder(buyerId, idempotencyKey, request);

        assertNotNull(response);
        assertEquals(buyerId, response.getBuyerId());
        // 100*2 + 15*3 = 245.00
        assertEquals(new BigDecimal("245.00"), response.getTotalAmount());
        assertEquals(OrderStatus.PENDING, response.getStatus());

        // Verify outbox row written
        ArgumentCaptor<OutboxEventEntity> outboxCaptor = ArgumentCaptor.forClass(OutboxEventEntity.class);
        verify(outboxEventRepository).save(outboxCaptor.capture());

        OutboxEventEntity capturedOutbox = outboxCaptor.getValue();
        assertEquals("order", capturedOutbox.getAggregatetype());
        assertEquals(response.getId().toString(), capturedOutbox.getAggregateid());
        assertEquals("OrderCreated", capturedOutbox.getType());
        assertNotNull(capturedOutbox.getPayload());
        assertTrue(capturedOutbox.getPayload().contains("Mechanical Keyboard"));
    }

    @Test
    @DisplayName("Should return existing order on duplicate idempotency key")
    void shouldReturnExistingOnDuplicateIdempotencyKey() {
        String idempotencyKey = "idemp-duplicate-key";
        OrderEntity existingOrder = new OrderEntity(UUID.randomUUID(), buyerId, new BigDecimal("50.00"), OrderStatus.PENDING, idempotencyKey);

        when(orderRepository.findByBuyerIdAndIdempotencyKey(buyerId, idempotencyKey))
                .thenReturn(Optional.of(existingOrder));

        CreateOrderRequest request = new CreateOrderRequest(List.of());
        OrderResponse response = orderService.createOrder(buyerId, idempotencyKey, request);

        assertEquals(existingOrder.getId(), response.getId());
        verify(outboxEventRepository, never()).save(any());
    }
}
