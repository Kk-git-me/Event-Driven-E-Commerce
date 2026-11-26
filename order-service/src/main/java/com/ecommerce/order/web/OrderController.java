package com.ecommerce.order.web;

import com.ecommerce.order.service.OrderService;
import com.ecommerce.order.web.dto.CreateOrderRequest;
import com.ecommerce.order.web.dto.OrderResponse;
import com.ecommerce.order.web.dto.OrderTrackingResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/orders")
public class OrderController {

    private final OrderService orderService;

    public OrderController(OrderService orderService) {
        this.orderService = orderService;
    }

    @PostMapping
    public ResponseEntity<OrderResponse> createOrder(
            @RequestHeader("X-User-Id") String buyerIdHeader,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CreateOrderRequest request) {
        UUID buyerId = UUID.fromString(buyerIdHeader);
        String safeIdempotencyKey = (idempotencyKey != null && !idempotencyKey.isBlank())
                ? idempotencyKey : UUID.randomUUID().toString();

        OrderResponse response = orderService.createOrder(buyerId, safeIdempotencyKey, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @GetMapping
    public ResponseEntity<List<OrderResponse>> listOrders(
            @RequestHeader("X-User-Id") String buyerIdHeader) {
        UUID buyerId = UUID.fromString(buyerIdHeader);
        return ResponseEntity.ok(orderService.getBuyerOrders(buyerId));
    }

    @GetMapping("/{orderId}")
    public ResponseEntity<OrderResponse> getOrder(
            @RequestHeader("X-User-Id") String buyerIdHeader,
            @PathVariable UUID orderId) {
        UUID buyerId = UUID.fromString(buyerIdHeader);
        return ResponseEntity.ok(orderService.getOrderById(buyerId, orderId));
    }

    @GetMapping("/{orderId}/tracking")
    public ResponseEntity<OrderTrackingResponse> getOrderTracking(
            @RequestHeader("X-User-Id") String buyerIdHeader,
            @PathVariable UUID orderId) {
        UUID buyerId = UUID.fromString(buyerIdHeader);
        return ResponseEntity.ok(orderService.getOrderTracking(buyerId, orderId));
    }
}
