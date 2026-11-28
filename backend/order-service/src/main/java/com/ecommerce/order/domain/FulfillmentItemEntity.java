package com.ecommerce.order.domain;

import jakarta.persistence.*;
import java.util.UUID;

@Entity
@Table(name = "fulfillment_items")
public class FulfillmentItemEntity {

    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "fulfillment_id", nullable = false)
    private SellerFulfillmentEntity fulfillment;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "order_item_id", nullable = false)
    private OrderItemEntity orderItem;

    @Column(nullable = false)
    private int quantity;

    public FulfillmentItemEntity() {
    }

    public FulfillmentItemEntity(UUID id, SellerFulfillmentEntity fulfillment, OrderItemEntity orderItem, int quantity) {
        this.id = id;
        this.fulfillment = fulfillment;
        this.orderItem = orderItem;
        this.quantity = quantity;
    }

    @PrePersist
    protected void onCreate() {
        if (id == null) {
            id = UUID.randomUUID();
        }
    }

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public SellerFulfillmentEntity getFulfillment() {
        return fulfillment;
    }

    public void setFulfillment(SellerFulfillmentEntity fulfillment) {
        this.fulfillment = fulfillment;
    }

    public OrderItemEntity getOrderItem() {
        return orderItem;
    }

    public void setOrderItem(OrderItemEntity orderItem) {
        this.orderItem = orderItem;
    }

    public int getQuantity() {
        return quantity;
    }

    public void setQuantity(int quantity) {
        this.quantity = quantity;
    }
}
