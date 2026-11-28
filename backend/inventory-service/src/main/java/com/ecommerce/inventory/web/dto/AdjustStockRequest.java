package com.ecommerce.inventory.web.dto;

import jakarta.validation.constraints.NotNull;
import java.util.UUID;

public record AdjustStockRequest(
        @NotNull(message = "Product ID is required")
        UUID productId,

        int quantity
) {}
