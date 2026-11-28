package com.ecommerce.order.web.dto;

import com.ecommerce.order.domain.FulfillmentStatus;
import com.ecommerce.order.domain.OrderEntity;
import com.ecommerce.order.domain.OrderStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public class OrderResponse {

    private UUID id;
    private UUID buyerId;
    private BigDecimal totalAmount;
    private OrderStatus status;
    private String idempotencyKey;
    private List<OrderItemResponse> items;
    private List<SellerFulfillmentSummary> fulfillments;
    private Instant createdAt;

    public OrderResponse() {
    }

    public OrderResponse(UUID id, UUID buyerId, BigDecimal totalAmount, OrderStatus status, String idempotencyKey,
                         List<OrderItemResponse> items, List<SellerFulfillmentSummary> fulfillments, Instant createdAt) {
        this.id = id;
        this.buyerId = buyerId;
        this.totalAmount = totalAmount;
        this.status = status;
        this.idempotencyKey = idempotencyKey;
        this.items = items;
        this.fulfillments = fulfillments;
        this.createdAt = createdAt;
    }

    public static OrderResponse fromEntity(OrderEntity entity) {
        List<OrderItemResponse> itemDtos = entity.getItems() != null
                ? entity.getItems().stream().map(i -> new OrderItemResponse(
                        i.getId(), i.getProductId(), i.getSellerId(), i.getProductName(), i.getUnitPrice(), i.getQuantity())).toList()
                : List.of();

        List<SellerFulfillmentSummary> fulfillmentDtos = entity.getFulfillments() != null
                ? entity.getFulfillments().stream().map(f -> new SellerFulfillmentSummary(
                        f.getId(), f.getSellerId(), f.getStatus())).toList()
                : List.of();

        return new OrderResponse(
                entity.getId(),
                entity.getBuyerId(),
                entity.getTotalAmount(),
                entity.getStatus(),
                entity.getIdempotencyKey(),
                itemDtos,
                fulfillmentDtos,
                entity.getCreatedAt()
        );
    }

    public record OrderItemResponse(
            UUID id,
            UUID productId,
            UUID sellerId,
            String productName,
            BigDecimal unitPrice,
            int quantity
    ) {}

    public record SellerFulfillmentSummary(
            UUID id,
            UUID sellerId,
            FulfillmentStatus status
    ) {}

    public UUID getId() {
        return id;
    }

    public UUID getBuyerId() {
        return buyerId;
    }

    public BigDecimal getTotalAmount() {
        return totalAmount;
    }

    public OrderStatus getStatus() {
        return status;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public List<OrderItemResponse> getItems() {
        return items;
    }

    public List<SellerFulfillmentSummary> getFulfillments() {
        return fulfillments;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
