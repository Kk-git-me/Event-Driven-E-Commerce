package com.ecommerce.order.web;

import com.ecommerce.order.service.SellerFulfillmentService;
import com.ecommerce.order.web.dto.RejectFulfillmentRequest;
import com.ecommerce.order.web.dto.SellerFulfillmentResponse;
import com.ecommerce.order.web.dto.ShipFulfillmentRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/seller")
public class SellerFulfillmentController {

    private final SellerFulfillmentService fulfillmentService;

    public SellerFulfillmentController(SellerFulfillmentService fulfillmentService) {
        this.fulfillmentService = fulfillmentService;
    }

    @GetMapping("/orders")
    public ResponseEntity<List<SellerFulfillmentResponse>> getSellerFulfillments(
            @RequestHeader("X-User-Id") String sellerIdHeader) {
        UUID sellerId = UUID.fromString(sellerIdHeader);
        return ResponseEntity.ok(fulfillmentService.listSellerFulfillments(sellerId));
    }

    @GetMapping("/fulfillments/{fulfillmentId}")
    public ResponseEntity<SellerFulfillmentResponse> getFulfillment(
            @RequestHeader("X-User-Id") String sellerIdHeader,
            @PathVariable UUID fulfillmentId) {
        UUID sellerId = UUID.fromString(sellerIdHeader);
        return ResponseEntity.ok(fulfillmentService.getFulfillment(sellerId, fulfillmentId));
    }

    @PostMapping("/fulfillments/{fulfillmentId}/accept")
    public ResponseEntity<SellerFulfillmentResponse> acceptFulfillment(
            @RequestHeader("X-User-Id") String sellerIdHeader,
            @PathVariable UUID fulfillmentId) {
        UUID sellerId = UUID.fromString(sellerIdHeader);
        return ResponseEntity.ok(fulfillmentService.acceptFulfillment(sellerId, fulfillmentId));
    }

    @PostMapping("/fulfillments/{fulfillmentId}/reject")
    public ResponseEntity<SellerFulfillmentResponse> rejectFulfillment(
            @RequestHeader("X-User-Id") String sellerIdHeader,
            @RequestHeader(value = "X-User-Role", required = false) String userRole,
            @PathVariable UUID fulfillmentId,
            @Valid @RequestBody(required = false) RejectFulfillmentRequest request) {
        requireSellerRole(userRole);
        UUID sellerId = UUID.fromString(sellerIdHeader);
        String reason = request != null ? request.reason() : null;
        return ResponseEntity.ok(fulfillmentService.rejectFulfillment(sellerId, fulfillmentId, reason));
    }

    @PostMapping("/fulfillments/{fulfillmentId}/ship")
    public ResponseEntity<SellerFulfillmentResponse> shipFulfillment(
            @RequestHeader("X-User-Id") String sellerIdHeader,
            @PathVariable UUID fulfillmentId,
            @RequestBody(required = false) ShipFulfillmentRequest request) {
        UUID sellerId = UUID.fromString(sellerIdHeader);
        return ResponseEntity.ok(fulfillmentService.shipFulfillment(sellerId, fulfillmentId, request));
    }

    @PostMapping("/fulfillments/{fulfillmentId}/deliver")
    public ResponseEntity<SellerFulfillmentResponse> deliverFulfillment(
            @RequestHeader("X-User-Id") String sellerIdHeader,
            @PathVariable UUID fulfillmentId) {
        UUID sellerId = UUID.fromString(sellerIdHeader);
        return ResponseEntity.ok(fulfillmentService.deliverFulfillment(sellerId, fulfillmentId));
    }

    private static void requireSellerRole(String userRole) {
        if (userRole == null || !"ROLE_SELLER".equalsIgnoreCase(userRole.trim())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "SELLER role required");
        }
    }
}
