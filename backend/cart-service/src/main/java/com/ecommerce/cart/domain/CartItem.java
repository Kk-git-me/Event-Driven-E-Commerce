package com.ecommerce.cart.domain;

import java.io.Serializable;
import java.time.Instant;
import java.util.UUID;

public class CartItem implements Serializable {

    private UUID productId;
    private int quantity;
    private Instant addedAt;

    public CartItem() {
        this.addedAt = Instant.now();
    }

    public CartItem(UUID productId, int quantity) {
        this.productId = productId;
        this.quantity = quantity;
        this.addedAt = Instant.now();
    }

    public UUID getProductId() {
        return productId;
    }

    public void setProductId(UUID productId) {
        this.productId = productId;
    }

    public int getQuantity() {
        return quantity;
    }

    public void setQuantity(int quantity) {
        this.quantity = quantity;
    }

    public Instant getAddedAt() {
        return addedAt;
    }

    public void setAddedAt(Instant addedAt) {
        this.addedAt = addedAt;
    }
}
