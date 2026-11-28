package com.ecommerce.inventory.service;

import com.ecommerce.inventory.web.dto.AdjustStockRequest;
import com.ecommerce.inventory.web.dto.InventoryResponse;
import com.ecommerce.inventory.web.dto.ReservationItemRequest;

import java.util.List;
import java.util.UUID;

public interface InventoryService {

    InventoryResponse adjustStock(AdjustStockRequest request);

    InventoryResponse getStock(UUID productId);

    boolean reserveInventory(UUID orderId, UUID correlationId, UUID causationId, List<ReservationItemRequest> items);

    boolean releaseInventory(UUID orderId, UUID correlationId, UUID causationId, String reason);
}
