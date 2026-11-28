package com.ecommerce.inventory.service;

import com.ecommerce.inventory.domain.InventoryEntity;
import com.ecommerce.inventory.repository.InventoryRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.orm.ObjectOptimisticLockingFailureException;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.*;

/**
 * Concurrency experiment test demonstrating behavioral differences
 * between Atomic Conditional, Optimistic, and Pessimistic locking
 * as mandated by AGENTS.md Section 7.
 */
@ExtendWith(MockitoExtension.class)
class InventoryLockingComparisonTest {

    @Mock
    private InventoryRepository inventoryRepository;

    private InventoryLockingExperimentService experimentService;

    @BeforeEach
    void setUp() {
        experimentService = new InventoryLockingExperimentService(inventoryRepository);
    }

    @Test
    @DisplayName("Atomic Conditional Update: prevents overselling without holding locks")
    void testAtomicConditionalUpdateBehavior() {
        UUID productId = UUID.randomUUID();

        // 1st attempt succeeds (stock was available)
        when(inventoryRepository.atomicReserve(eq(productId), eq(5), any())).thenReturn(1);
        boolean attempt1 = experimentService.reserveAtomicConditional(productId, 5);
        assertTrue(attempt1);

        // 2nd attempt fails because remaining stock was insufficient (0 rows updated)
        when(inventoryRepository.atomicReserve(eq(productId), eq(10), any())).thenReturn(0);
        boolean attempt2 = experimentService.reserveAtomicConditional(productId, 10);
        assertFalse(attempt2);

        verify(inventoryRepository, times(2)).atomicReserve(eq(productId), anyInt(), any());
    }

    @Test
    @DisplayName("Optimistic Locking: detects concurrent modification via @Version collision")
    void testOptimisticLockingCollision() {
        UUID productId = UUID.randomUUID();
        InventoryEntity entity = new InventoryEntity(UUID.randomUUID(), productId, 10, 0, Instant.now());
        when(inventoryRepository.findByProductId(productId)).thenReturn(Optional.of(entity));

        // Simulate JPA throwing ObjectOptimisticLockingFailureException on version mismatch
        when(inventoryRepository.save(any(InventoryEntity.class)))
                .thenThrow(new ObjectOptimisticLockingFailureException(InventoryEntity.class, entity.getId()));

        assertThrows(ObjectOptimisticLockingFailureException.class, () ->
                experimentService.reserveOptimistic(productId, 2)
        );
    }

    @Test
    @DisplayName("Pessimistic Locking: acquires exclusive row lock before updating")
    void testPessimisticLockingBehavior() {
        UUID productId = UUID.randomUUID();
        InventoryEntity entity = new InventoryEntity(UUID.randomUUID(), productId, 10, 0, Instant.now());
        when(inventoryRepository.findByProductIdWithPessimisticLock(productId)).thenReturn(Optional.of(entity));
        when(inventoryRepository.save(any(InventoryEntity.class))).thenAnswer(i -> i.getArgument(0));

        boolean reserved = experimentService.reservePessimistic(productId, 4);

        assertTrue(reserved);
        assertEquals(6, entity.getAvailableQuantity());
        assertEquals(4, entity.getReservedQuantity());
        verify(inventoryRepository).findByProductIdWithPessimisticLock(productId);
    }
}
