package com.ecommerce.inventory.service;

import com.ecommerce.inventory.domain.InventoryEntity;
import com.ecommerce.inventory.repository.InventoryRepository;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

/**
 * Service providing three distinct locking mechanisms for concurrency experimentation
 * as required by AGENTS.md Section 7:
 * 1. Atomic Conditional Update (WHERE available >= qty)
 * 2. Optimistic Locking (@Version)
 * 3. Pessimistic Locking (SELECT FOR UPDATE)
 */
@Service
public class InventoryLockingExperimentService {

    private final InventoryRepository inventoryRepository;

    public InventoryLockingExperimentService(InventoryRepository inventoryRepository) {
        this.inventoryRepository = inventoryRepository;
    }

    /**
     * 1. Atomic Conditional Update
     */
    @Transactional
    public boolean reserveAtomicConditional(UUID productId, int quantity) {
        int rowsUpdated = inventoryRepository.atomicReserve(productId, quantity, Instant.now());
        return rowsUpdated > 0;
    }

    /**
     * 2. Optimistic Locking: Reads entity and relies on @Version on save.
     * Throws ObjectOptimisticLockingFailureException if modified concurrently.
     */
    @Transactional
    public boolean reserveOptimistic(UUID productId, int quantity) {
        InventoryEntity inventory = inventoryRepository.findByProductId(productId)
                .orElseThrow(() -> new IllegalArgumentException("Product not found: " + productId));

        if (inventory.getAvailableQuantity() < quantity) {
            return false;
        }

        inventory.setAvailableQuantity(inventory.getAvailableQuantity() - quantity);
        inventory.setReservedQuantity(inventory.getReservedQuantity() + quantity);
        inventory.setUpdatedAt(Instant.now());
        inventoryRepository.save(inventory); // triggers @Version check
        return true;
    }

    /**
     * 3. Pessimistic Locking: Acquires exclusive row lock (SELECT FOR UPDATE)
     */
    @Transactional
    public boolean reservePessimistic(UUID productId, int quantity) {
        InventoryEntity inventory = inventoryRepository.findByProductIdWithPessimisticLock(productId)
                .orElseThrow(() -> new IllegalArgumentException("Product not found: " + productId));

        if (inventory.getAvailableQuantity() < quantity) {
            return false;
        }

        inventory.setAvailableQuantity(inventory.getAvailableQuantity() - quantity);
        inventory.setReservedQuantity(inventory.getReservedQuantity() + quantity);
        inventory.setUpdatedAt(Instant.now());
        inventoryRepository.save(inventory);
        return true;
    }
}
