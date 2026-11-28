package com.ecommerce.inventory.consumer;

import com.ecommerce.events.OrderCreatedEvent;
import com.ecommerce.inventory.domain.ProcessedEventEntity;
import com.ecommerce.inventory.repository.ProcessedEventRepository;
import com.ecommerce.inventory.service.InventoryService;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.support.Acknowledgment;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OrderCreatedEventListenerTest {

    @Mock
    private InventoryService inventoryService;
    @Mock
    private ProcessedEventRepository processedEventRepository;
    @Mock
    private Acknowledgment ack;

    private OrderCreatedEventListener listener;
    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        objectMapper = JsonMapper.builder().build();
        listener = new OrderCreatedEventListener(inventoryService, processedEventRepository, objectMapper);
    }

    @Test
    @DisplayName("Should process new OrderCreated event and mark it as processed")
    void testProcessNewOrderCreatedEvent() throws Exception {
        UUID orderId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        UUID productId = UUID.randomUUID();

        OrderCreatedEvent event = new OrderCreatedEvent(
                eventId,
                "OrderCreated",
                1,
                Instant.now(),
                "Order",
                orderId.toString(),
                orderId,
                null,
                orderId,
                UUID.randomUUID(),
                new BigDecimal("99.99"),
                "PENDING",
                List.of(new OrderCreatedEvent.OrderItemPayload(productId, UUID.randomUUID(), "Test Product", new BigDecimal("99.99"), 1))
        );

        String json = objectMapper.writeValueAsString(event);

        when(processedEventRepository.existsById(eventId)).thenReturn(false);

        listener.onOrderCreated(json, ack);

        verify(inventoryService).reserveInventory(eq(orderId), eq(orderId), eq(eventId), any());
        verify(processedEventRepository).save(any(ProcessedEventEntity.class));
        verify(ack).acknowledge();
    }

    @Test
    @DisplayName("Should skip already processed OrderCreated event (idempotency deduplication)")
    void testSkipDuplicateOrderCreatedEvent() throws Exception {
        UUID eventId = UUID.randomUUID();
        OrderCreatedEvent event = new OrderCreatedEvent(
                eventId,
                "OrderCreated",
                1,
                Instant.now(),
                "Order",
                "123",
                UUID.randomUUID(),
                null,
                UUID.randomUUID(),
                UUID.randomUUID(),
                BigDecimal.TEN,
                "PENDING",
                List.of()
        );

        String json = objectMapper.writeValueAsString(event);
        when(processedEventRepository.existsById(eventId)).thenReturn(true);

        listener.onOrderCreated(json, ack);

        verify(inventoryService, never()).reserveInventory(any(), any(), any(), any());
        verify(processedEventRepository, never()).save(any());
        verify(ack).acknowledge();
    }
}
