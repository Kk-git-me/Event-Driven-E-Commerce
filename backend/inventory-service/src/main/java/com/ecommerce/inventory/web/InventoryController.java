package com.ecommerce.inventory.web;

import com.ecommerce.inventory.service.InventoryService;
import com.ecommerce.inventory.web.dto.AdjustStockRequest;
import com.ecommerce.inventory.web.dto.InventoryResponse;
import com.ecommerce.inventory.web.dto.ReservationItemRequest;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/inventory")
public class InventoryController {

    private final InventoryService inventoryService;

    public InventoryController(InventoryService inventoryService) {
        this.inventoryService = inventoryService;
    }

    @PostMapping("/stock")
    public ResponseEntity<InventoryResponse> adjustStock(@Valid @RequestBody AdjustStockRequest request) {
        return ResponseEntity.ok(inventoryService.adjustStock(request));
    }

    @GetMapping("/{productId}")
    public ResponseEntity<InventoryResponse> getStock(@PathVariable UUID productId) {
        return ResponseEntity.ok(inventoryService.getStock(productId));
    }

    @PostMapping("/reserve")
    public ResponseEntity<Boolean> reserveStock(@RequestParam UUID orderId,
                                                @RequestBody List<ReservationItemRequest> items) {
        boolean reserved = inventoryService.reserveInventory(orderId, UUID.randomUUID(), null, items);
        return ResponseEntity.ok(reserved);
    }

    @PostMapping("/release")
    public ResponseEntity<Boolean> releaseStock(@RequestParam UUID orderId,
                                                @RequestParam(defaultValue = "Manual release") String reason) {
        boolean released = inventoryService.releaseInventory(orderId, UUID.randomUUID(), null, reason);
        return ResponseEntity.ok(released);
    }
}
