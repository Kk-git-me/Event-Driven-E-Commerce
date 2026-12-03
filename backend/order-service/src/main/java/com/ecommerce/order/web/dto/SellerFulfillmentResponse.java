package com.ecommerce.order.web.dto;

import com.ecommerce.order.domain.FulfillmentItemEntity;
import com.ecommerce.order.domain.FulfillmentStatus;
import com.ecommerce.order.domain.OrderEntity;
import com.ecommerce.order.domain.OrderItemEntity;
import com.ecommerce.order.domain.OrderStatus;
import com.ecommerce.order.domain.SellerFulfillmentEntity;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record SellerFulfillmentResponse(
        UUID id,
        UUID sellerId,
        FulfillmentStatus status,
        Instant createdAt,
        Instant updatedAt,
        OrderSummary order,
        List<FulfillmentItemResponse> items,
        String rejectionReason,
        Instant rejectedAt
        
) {
    public record OrderSummary(
            UUID id,
            OrderStatus status
    ) {}

    public record OrderItemSummary(
            UUID id,
            UUID productId,
            String productName,
            BigDecimal unitPrice,
            int quantity
    ) {}

    public record FulfillmentItemResponse(
            UUID id,
            int quantity,
            OrderItemSummary orderItem
    ) {}

    public static SellerFulfillmentResponse fromEntity(SellerFulfillmentEntity entity) {
        OrderEntity orderEntity = entity.getOrder();
        OrderSummary orderSummary = orderEntity != null
                ? new OrderSummary(orderEntity.getId(), orderEntity.getStatus())
                : null;

        List<FulfillmentItemResponse> itemResponses = entity.getItems() != null
                ? entity.getItems().stream()
                        .map(SellerFulfillmentResponse::mapItem)
                        .toList()
                : List.of();

        return new SellerFulfillmentResponse(
                entity.getId(),
                entity.getSellerId(),
                entity.getStatus(),
                entity.getCreatedAt(),
                entity.getUpdatedAt(),
                orderSummary,
                itemResponses,
                entity.getRejectionReason(),
                entity.getRejectedAt()
        );
    }

    private static FulfillmentItemResponse mapItem(FulfillmentItemEntity item) {
        OrderItemEntity orderItem = item.getOrderItem();
        OrderItemSummary itemSummary = orderItem != null
                ? new OrderItemSummary(
                        orderItem.getId(),
                        orderItem.getProductId(),
                        orderItem.getProductName(),
                        orderItem.getUnitPrice(),
                        orderItem.getQuantity()
                )
                : null;

        return new FulfillmentItemResponse(item.getId(), item.getQuantity(), itemSummary);
    }
}
