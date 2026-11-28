package com.ecommerce.inventory.repository;

import com.ecommerce.inventory.domain.InventoryEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface InventoryRepository extends JpaRepository<InventoryEntity, UUID> {

    Optional<InventoryEntity> findByProductId(UUID productId);

    @Modifying
    @Query("UPDATE InventoryEntity i " +
           "SET i.availableQuantity = i.availableQuantity - :qty, " +
           "    i.reservedQuantity = i.reservedQuantity + :qty, " +
           "    i.updatedAt = :now " +
           "WHERE i.productId = :productId AND i.availableQuantity >= :qty")
    int atomicReserve(@Param("productId") UUID productId, @Param("qty") int qty, @Param("now") Instant now);

    @Modifying
    @Query("UPDATE InventoryEntity i " +
           "SET i.availableQuantity = i.availableQuantity + :qty, " +
           "    i.reservedQuantity = i.reservedQuantity - :qty, " +
           "    i.updatedAt = :now " +
           "WHERE i.productId = :productId AND i.reservedQuantity >= :qty")
    int atomicRelease(@Param("productId") UUID productId, @Param("qty") int qty, @Param("now") Instant now);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT i FROM InventoryEntity i WHERE i.productId = :productId")
    Optional<InventoryEntity> findByProductIdWithPessimisticLock(@Param("productId") UUID productId);
}
