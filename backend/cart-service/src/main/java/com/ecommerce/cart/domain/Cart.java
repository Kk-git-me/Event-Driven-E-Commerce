package com.ecommerce.cart.domain;

import java.io.Serializable;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public class Cart implements Serializable {

    private UUID buyerId;
    private Map<UUID, CartItem> items = new HashMap<>();
    private Instant updatedAt;

    public Cart() {
        this.updatedAt = Instant.now();
    }

    public Cart(UUID buyerId) {
        this.buyerId = buyerId;
        this.updatedAt = Instant.now();
    }

    public UUID getBuyerId() {
        return buyerId;
    }

    public void setBuyerId(UUID buyerId) {
        this.buyerId = buyerId;
    }

    public Map<UUID, CartItem> getItems() {
        return items;
    }

    public void setItems(Map<UUID, CartItem> items) {
        this.items = items;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(Instant updatedAt) {
        this.updatedAt = updatedAt;
    }
}
