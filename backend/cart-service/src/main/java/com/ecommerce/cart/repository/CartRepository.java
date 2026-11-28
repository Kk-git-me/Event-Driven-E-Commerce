package com.ecommerce.cart.repository;

import com.ecommerce.cart.domain.Cart;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

public interface CartRepository {
    Optional<Cart> findByBuyerId(UUID buyerId);
    void save(Cart cart, Duration ttl);
    void deleteByBuyerId(UUID buyerId);
}
