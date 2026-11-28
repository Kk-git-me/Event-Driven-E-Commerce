package com.ecommerce.cart.web;

import com.ecommerce.cart.domain.Cart;
import com.ecommerce.cart.service.CartService;
import com.ecommerce.cart.web.dto.AddCartItemRequest;
import com.ecommerce.cart.web.dto.UpdateCartItemRequest;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/cart")
public class CartController {

    private final CartService cartService;

    public CartController(CartService cartService) {
        this.cartService = cartService;
    }

    @GetMapping
    public ResponseEntity<Cart> getCart(@RequestHeader("X-User-Id") String buyerIdHeader) {
        UUID buyerId = UUID.fromString(buyerIdHeader);
        return ResponseEntity.ok(cartService.getCart(buyerId));
    }

    @PostMapping("/items")
    public ResponseEntity<Cart> addItem(
            @RequestHeader("X-User-Id") String buyerIdHeader,
            @Valid @RequestBody AddCartItemRequest request) {
        UUID buyerId = UUID.fromString(buyerIdHeader);
        return ResponseEntity.ok(cartService.addItem(buyerId, request));
    }

    @PutMapping("/items/{productId}")
    public ResponseEntity<Cart> updateItem(
            @RequestHeader("X-User-Id") String buyerIdHeader,
            @PathVariable UUID productId,
            @Valid @RequestBody UpdateCartItemRequest request) {
        UUID buyerId = UUID.fromString(buyerIdHeader);
        return ResponseEntity.ok(cartService.updateItemQuantity(buyerId, productId, request.getQuantity()));
    }

    @DeleteMapping("/items/{productId}")
    public ResponseEntity<Cart> removeItem(
            @RequestHeader("X-User-Id") String buyerIdHeader,
            @PathVariable UUID productId) {
        UUID buyerId = UUID.fromString(buyerIdHeader);
        return ResponseEntity.ok(cartService.removeItem(buyerId, productId));
    }

    @DeleteMapping
    public ResponseEntity<Void> clearCart(@RequestHeader("X-User-Id") String buyerIdHeader) {
        UUID buyerId = UUID.fromString(buyerIdHeader);
        cartService.clearCart(buyerId);
        return ResponseEntity.noContent().build();
    }
}
