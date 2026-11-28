package com.ecommerce.inventory.web.dto;

import java.time.Instant;
import java.util.UUID;

public record InventoryResponse(
        UUID id,
        UUID productId,
        int availableQuantity,
        int reservedQuantity,
        Instant updatedAt
) {}
