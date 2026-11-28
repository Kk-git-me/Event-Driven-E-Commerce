package com.ecommerce.inventory.service;

import com.ecommerce.inventory.domain.InventoryEntity;
import com.ecommerce.inventory.domain.InventoryReservationEntity;
import com.ecommerce.inventory.domain.OutboxEventEntity;
import com.ecommerce.inventory.domain.ReservationStatus;
import com.ecommerce.inventory.repository.*;
import com.ecommerce.inventory.web.dto.AdjustStockRequest;
import com.ecommerce.inventory.web.dto.InventoryResponse;
import com.ecommerce.inventory.web.dto.ReservationItemRequest;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class InventoryServiceTest {

    @Mock
    private InventoryRepository inventoryRepository;
    @Mock
    private InventoryReservationRepository reservationRepository;
    @Mock
    private ReservationItemRepository reservationItemRepository;
    @Mock
    private OutboxEventRepository outboxRepository;

    private InventoryService inventoryService;

    @BeforeEach
    void setUp() {
        ObjectMapper objectMapper = JsonMapper.builder().build();
        inventoryService = new InventoryServiceImpl(
                inventoryRepository,
                reservationRepository,
                reservationItemRepository,
                outboxRepository,
                objectMapper
        );
    }

    @Test
    @DisplayName("adjustStock should increase available quantity")
    void testAdjustStock() {
        UUID productId = UUID.randomUUID();
        InventoryEntity existing = new InventoryEntity(UUID.randomUUID(), productId, 10, 0, Instant.now());
        when(inventoryRepository.findByProductId(productId)).thenReturn(Optional.of(existing));
        when(inventoryRepository.save(any(InventoryEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        InventoryResponse response = inventoryService.adjustStock(new AdjustStockRequest(productId, 5));

        assertEquals(15, response.availableQuantity());
        assertEquals(0, response.reservedQuantity());
    }

    @Test
    @DisplayName("reserveInventory should succeed and emit InventoryReserved outbox event when all stock is available")
    void testReserveInventorySuccess() {
        UUID orderId = UUID.randomUUID();
        UUID product1 = UUID.randomUUID();
        UUID product2 = UUID.randomUUID();

        when(reservationRepository.findByOrderId(orderId)).thenReturn(Optional.empty());
        when(inventoryRepository.atomicReserve(eq(product1), anyInt(), any())).thenReturn(1);
        when(inventoryRepository.atomicReserve(eq(product2), anyInt(), any())).thenReturn(1);

        List<ReservationItemRequest> items = List.of(
                new ReservationItemRequest(product1, 2),
                new ReservationItemRequest(product2, 3)
        );

        boolean reserved = inventoryService.reserveInventory(orderId, UUID.randomUUID(), null, items);

        assertTrue(reserved);
        verify(reservationRepository).save(any(InventoryReservationEntity.class));

        ArgumentCaptor<OutboxEventEntity> outboxCaptor = ArgumentCaptor.forClass(OutboxEventEntity.class);
        verify(outboxRepository).save(outboxCaptor.capture());
        assertEquals("InventoryReserved", outboxCaptor.getValue().getType());
        assertEquals(orderId.toString(), outboxCaptor.getValue().getAggregateId());
    }

    @Test
    @DisplayName("reserveInventory should rollback partial reservations and emit InventoryRejected when any item is out of stock")
    void testReserveInventoryPartialFailureCompensates() {
        UUID orderId = UUID.randomUUID();
        // Use two product IDs sorted
        UUID p1 = UUID.fromString("00000000-0000-0000-0000-000000000001");
        UUID p2 = UUID.fromString("00000000-0000-0000-0000-000000000002");

        when(reservationRepository.findByOrderId(orderId)).thenReturn(Optional.empty());
        // p1 succeeds, p2 fails
        when(inventoryRepository.atomicReserve(eq(p1), eq(2), any())).thenReturn(1);
        when(inventoryRepository.atomicReserve(eq(p2), eq(5), any())).thenReturn(0);

        List<ReservationItemRequest> items = List.of(
                new ReservationItemRequest(p1, 2),
                new ReservationItemRequest(p2, 5)
        );

        boolean reserved = inventoryService.reserveInventory(orderId, UUID.randomUUID(), null, items);

        assertFalse(reserved);
        // Verify compensation: p1 is released
        verify(inventoryRepository).atomicRelease(eq(p1), eq(2), any());

        ArgumentCaptor<OutboxEventEntity> outboxCaptor = ArgumentCaptor.forClass(OutboxEventEntity.class);
        verify(outboxRepository).save(outboxCaptor.capture());
        assertEquals("InventoryRejected", outboxCaptor.getValue().getType());
    }

    @Test
    @DisplayName("releaseInventory should release reserved stock and emit InventoryReleased outbox event")
    void testReleaseInventory() {
        UUID orderId = UUID.randomUUID();
        UUID productId = UUID.randomUUID();
        InventoryReservationEntity reservation = new InventoryReservationEntity(
                UUID.randomUUID(),
                orderId,
                ReservationStatus.CONFIRMED,
                Instant.now(),
                Instant.now()
        );
        reservation.addItem(new com.ecommerce.inventory.domain.ReservationItemEntity(UUID.randomUUID(), productId, 3));

        when(reservationRepository.findByOrderId(orderId)).thenReturn(Optional.of(reservation));

        boolean released = inventoryService.releaseInventory(orderId, UUID.randomUUID(), null, "Order Cancelled");

        assertTrue(released);
        verify(inventoryRepository).atomicRelease(eq(productId), eq(3), any());
        assertEquals(ReservationStatus.RELEASED, reservation.getStatus());

        ArgumentCaptor<OutboxEventEntity> outboxCaptor = ArgumentCaptor.forClass(OutboxEventEntity.class);
        verify(outboxRepository).save(outboxCaptor.capture());
        assertEquals("InventoryReleased", outboxCaptor.getValue().getType());
    }
}
