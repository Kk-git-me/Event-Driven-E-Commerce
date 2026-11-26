package com.ecommerce.inventory.web.dto;

import java.util.UUID;

public record ReservationItemRequest(
        UUID productId,
        int quantity
) {}
