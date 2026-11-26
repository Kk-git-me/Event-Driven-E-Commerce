package com.ecommerce.cart.service;

import com.ecommerce.cart.domain.Cart;
import com.ecommerce.cart.domain.CartItem;
import com.ecommerce.cart.repository.CartRepository;
import com.ecommerce.cart.web.dto.AddCartItemRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

@Service
public class CartService {

    private final CartRepository cartRepository;

    @Value("${cart.ttl-days:7}")
    private int ttlDays;

    public CartService(CartRepository cartRepository) {
        this.cartRepository = cartRepository;
    }

    public Cart getCart(UUID buyerId) {
        return cartRepository.findByBuyerId(buyerId)
                .orElseGet(() -> new Cart(buyerId));
    }

    public Cart addItem(UUID buyerId, AddCartItemRequest request) {
        Cart cart = getCart(buyerId);
        CartItem existing = cart.getItems().get(request.getProductId());
        if (existing != null) {
            existing.setQuantity(existing.getQuantity() + request.getQuantity());
        } else {
            cart.getItems().put(request.getProductId(), new CartItem(request.getProductId(), request.getQuantity()));
        }
        cart.setUpdatedAt(Instant.now());
        cartRepository.save(cart, Duration.ofDays(ttlDays));
        return cart;
    }

    public Cart updateItemQuantity(UUID buyerId, UUID productId, int quantity) {
        Cart cart = getCart(buyerId);
        if (cart.getItems().containsKey(productId)) {
            cart.getItems().get(productId).setQuantity(quantity);
            cart.setUpdatedAt(Instant.now());
            cartRepository.save(cart, Duration.ofDays(ttlDays));
        }
        return cart;
    }

    public Cart removeItem(UUID buyerId, UUID productId) {
        Cart cart = getCart(buyerId);
        cart.getItems().remove(productId);
        cart.setUpdatedAt(Instant.now());
        cartRepository.save(cart, Duration.ofDays(ttlDays));
        return cart;
    }

    public void clearCart(UUID buyerId) {
        cartRepository.deleteByBuyerId(buyerId);
    }
}
