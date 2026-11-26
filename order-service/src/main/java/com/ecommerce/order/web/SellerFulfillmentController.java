package com.ecommerce.order.web;

import com.ecommerce.order.domain.SellerFulfillmentEntity;
import com.ecommerce.order.repository.SellerFulfillmentRepository;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/seller")
public class SellerFulfillmentController {

    private final SellerFulfillmentRepository fulfillmentRepository;

    public SellerFulfillmentController(SellerFulfillmentRepository fulfillmentRepository) {
        this.fulfillmentRepository = fulfillmentRepository;
    }

    @GetMapping("/orders")
    public ResponseEntity<List<SellerFulfillmentEntity>> getSellerFulfillments(
            @RequestHeader("X-User-Id") String sellerIdHeader) {
        UUID sellerId = UUID.fromString(sellerIdHeader);
        return ResponseEntity.ok(fulfillmentRepository.findBySellerIdOrderByCreatedAtDesc(sellerId));
    }

    @GetMapping("/fulfillments/{fulfillmentId}")
    public ResponseEntity<SellerFulfillmentEntity> getFulfillment(
            @RequestHeader("X-User-Id") String sellerIdHeader,
            @PathVariable UUID fulfillmentId) {
        UUID sellerId = UUID.fromString(sellerIdHeader);
        return fulfillmentRepository.findById(fulfillmentId)
                .filter(f -> f.getSellerId().equals(sellerId))
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }
}
