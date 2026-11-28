package com.ecommerce.inventory.domain;

import jakarta.persistence.*;
import java.util.UUID;

@Entity
@Table(name = "inventory_reservation_items")
public class ReservationItemEntity {

    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reservation_id", nullable = false)
    private InventoryReservationEntity reservation;

    @Column(name = "product_id", nullable = false)
    private UUID productId;

    @Column(name = "quantity", nullable = false)
    private int quantity;

    public ReservationItemEntity() {
    }

    public ReservationItemEntity(UUID id, UUID productId, int quantity) {
        this.id = id;
        this.productId = productId;
        this.quantity = quantity;
    }

    public UUID getId() {
        return id;
    }

    public InventoryReservationEntity getReservation() {
        return reservation;
    }

    public void setReservation(InventoryReservationEntity reservation) {
        this.reservation = reservation;
    }

    public UUID getProductId() {
        return productId;
    }

    public int getQuantity() {
        return quantity;
    }
}
