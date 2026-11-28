package com.ecommerce.order.web;

import com.ecommerce.order.domain.FulfillmentItemEntity;
import com.ecommerce.order.domain.FulfillmentStatus;
import com.ecommerce.order.domain.OrderEntity;
import com.ecommerce.order.domain.OrderItemEntity;
import com.ecommerce.order.domain.OrderStatus;
import com.ecommerce.order.domain.OutboxEventEntity;
import com.ecommerce.order.domain.SellerFulfillmentEntity;
import com.ecommerce.order.repository.OrderRepository;
import com.ecommerce.order.repository.OrderStatusHistoryRepository;
import com.ecommerce.order.repository.OutboxEventRepository;
import com.ecommerce.order.repository.SellerFulfillmentRepository;
import com.ecommerce.order.service.OrderTrackingStreamService;
import com.ecommerce.order.service.SellerFulfillmentService;
import com.ecommerce.order.web.dto.SellerFulfillmentResponse;
import com.ecommerce.order.web.dto.ShipFulfillmentRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class SellerFulfillmentControllerTest {

    @Mock
    private SellerFulfillmentRepository fulfillmentRepository;
    @Mock
    private OrderRepository orderRepository;
    @Mock
    private OrderStatusHistoryRepository statusHistoryRepository;
    @Mock
    private OutboxEventRepository outboxRepository;

    private SellerFulfillmentController controller;
    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        objectMapper = JsonMapper.builder().build();
        SellerFulfillmentService fulfillmentService = new SellerFulfillmentService(
                fulfillmentRepository,
                orderRepository,
                statusHistoryRepository,
                outboxRepository,
                new OrderTrackingStreamService(),
                objectMapper
        );
        controller = new SellerFulfillmentController(fulfillmentService);
    }

    @Test
    @DisplayName("Should map seller fulfillments to DTO without bidirectional entity cycles")
    void shouldReturnMappedFulfillmentsAndSerializeCleanly() throws Exception {
        UUID sellerId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        UUID fulfillmentId = UUID.randomUUID();

        OrderEntity order = new OrderEntity(orderId, UUID.randomUUID(), new BigDecimal("149.99"), OrderStatus.CONFIRMED, "idem-1");
        OrderItemEntity orderItem = new OrderItemEntity(UUID.randomUUID(), order, sellerId, UUID.randomUUID(), "Mechanical Keyboard", new BigDecimal("149.99"), 1);
        SellerFulfillmentEntity fulfillment = new SellerFulfillmentEntity(fulfillmentId, order, sellerId, FulfillmentStatus.PENDING);
        FulfillmentItemEntity fulfillmentItem = new FulfillmentItemEntity(UUID.randomUUID(), fulfillment, orderItem, 1);
        fulfillment.setItems(List.of(fulfillmentItem));
        order.setFulfillments(List.of(fulfillment));

        when(fulfillmentRepository.findBySellerIdOrderByCreatedAtDesc(sellerId))
                .thenReturn(List.of(fulfillment));

        ResponseEntity<List<SellerFulfillmentResponse>> result = controller.getSellerFulfillments(sellerId.toString());

        assertEquals(HttpStatus.OK, result.getStatusCode());
        assertNotNull(result.getBody());
        assertEquals(1, result.getBody().size());

        SellerFulfillmentResponse dto = result.getBody().getFirst();
        assertEquals(fulfillmentId, dto.id());
        assertEquals(orderId, dto.order().id());
        assertEquals("Mechanical Keyboard", dto.items().getFirst().orderItem().productName());

        String json = objectMapper.writeValueAsString(result.getBody());
        assertTrue(json.contains("Mechanical Keyboard"));
    }

    @Test
    @DisplayName("Should enforce seller ownership when fetching single fulfillment")
    void shouldEnforceSellerOwnershipOnGetFulfillment() {
        UUID ownerId = UUID.randomUUID();
        UUID otherSellerId = UUID.randomUUID();
        UUID fulfillmentId = UUID.randomUUID();

        OrderEntity order = new OrderEntity(UUID.randomUUID(), UUID.randomUUID(), new BigDecimal("50.00"), OrderStatus.CONFIRMED, "idem-2");
        SellerFulfillmentEntity fulfillment = new SellerFulfillmentEntity(fulfillmentId, order, ownerId, FulfillmentStatus.PROCESSING);

        when(fulfillmentRepository.findDetailedById(fulfillmentId)).thenReturn(Optional.of(fulfillment));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> controller.getFulfillment(otherSellerId.toString(), fulfillmentId));
        assertEquals(HttpStatus.NOT_FOUND, ex.getStatusCode());

        ResponseEntity<SellerFulfillmentResponse> ownerResult = controller.getFulfillment(ownerId.toString(), fulfillmentId);
        assertEquals(HttpStatus.OK, ownerResult.getStatusCode());
        assertEquals(fulfillmentId, ownerResult.getBody().id());
    }

    @Test
    @DisplayName("Should reject fulfillment transition before order is CONFIRMED")
    void shouldRejectAcceptWhenOrderNotConfirmed() {
        UUID sellerId = UUID.randomUUID();
        UUID fulfillmentId = UUID.randomUUID();
        OrderEntity pendingOrder = new OrderEntity(UUID.randomUUID(), UUID.randomUUID(), BigDecimal.TEN, OrderStatus.PENDING, "idem-3");
        SellerFulfillmentEntity fulfillment = new SellerFulfillmentEntity(fulfillmentId, pendingOrder, sellerId, FulfillmentStatus.PENDING);

        when(fulfillmentRepository.findDetailedById(fulfillmentId)).thenReturn(Optional.of(fulfillment));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> controller.acceptFulfillment(sellerId.toString(), fulfillmentId));
        assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
    }

    @Test
    @DisplayName("Should transition CONFIRMED fulfillment through accept, ship, and deliver with outbox events")
    void shouldAdvanceConfirmedFulfillmentLifecycle() {
        UUID sellerId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        UUID fulfillmentId = UUID.randomUUID();

        OrderEntity order = new OrderEntity(orderId, UUID.randomUUID(), BigDecimal.TEN, OrderStatus.CONFIRMED, "idem-4");
        SellerFulfillmentEntity fulfillment = new SellerFulfillmentEntity(fulfillmentId, order, sellerId, FulfillmentStatus.PENDING);

        when(fulfillmentRepository.findDetailedById(fulfillmentId)).thenReturn(Optional.of(fulfillment));
        when(fulfillmentRepository.findByOrderId(orderId)).thenReturn(List.of(fulfillment));
        when(fulfillmentRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(orderRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        ResponseEntity<SellerFulfillmentResponse> accepted = controller.acceptFulfillment(sellerId.toString(), fulfillmentId);
        assertEquals(FulfillmentStatus.PROCESSING, accepted.getBody().status());
        assertEquals(OrderStatus.PROCESSING, order.getStatus());

        ResponseEntity<SellerFulfillmentResponse> shipped = controller.shipFulfillment(
                sellerId.toString(), fulfillmentId, new ShipFulfillmentRequest("TRACK-999", "UPS"));
        assertEquals(FulfillmentStatus.SHIPPED, shipped.getBody().status());
        assertEquals(OrderStatus.SHIPPED, order.getStatus());

        ResponseEntity<SellerFulfillmentResponse> delivered = controller.deliverFulfillment(sellerId.toString(), fulfillmentId);
        assertEquals(FulfillmentStatus.DELIVERED, delivered.getBody().status());
        assertEquals(OrderStatus.DELIVERED, order.getStatus());

        ArgumentCaptor<OutboxEventEntity> outboxCaptor = ArgumentCaptor.forClass(OutboxEventEntity.class);
        verify(outboxRepository, times(2)).save(outboxCaptor.capture());
        assertEquals("FulfillmentAccepted", outboxCaptor.getAllValues().get(0).getType());
        assertEquals("FulfillmentShipped", outboxCaptor.getAllValues().get(1).getType());
        verify(statusHistoryRepository, times(3)).save(any());
    }
}
