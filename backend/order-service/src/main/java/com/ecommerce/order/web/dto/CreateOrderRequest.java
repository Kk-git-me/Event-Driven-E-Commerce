package com.ecommerce.order.web.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public class CreateOrderRequest {

    @NotEmpty(message = "Order must contain at least one item")
    @Valid
    private List<OrderItemDto> items;

    public CreateOrderRequest() {
    }

    public CreateOrderRequest(List<OrderItemDto> items) {
        this.items = items;
    }

    public List<OrderItemDto> getItems() {
        return items;
    }

    public void setItems(List<OrderItemDto> items) {
        this.items = items;
    }

    public static class OrderItemDto {
        @NotNull(message = "Product ID is required")
        private UUID productId;

        @NotNull(message = "Seller ID is required")
        private UUID sellerId;

        @NotBlank(message = "Product name is required")
        private String productName;

        @NotNull(message = "Unit price is required")
        @DecimalMin(value = "0.00", message = "Price cannot be negative")
        private BigDecimal unitPrice;

        @Min(value = 1, message = "Quantity must be at least 1")
        private int quantity;

        public OrderItemDto() {
        }

        public OrderItemDto(UUID productId, UUID sellerId, String productName, BigDecimal unitPrice, int quantity) {
            this.productId = productId;
            this.sellerId = sellerId;
            this.productName = productName;
            this.unitPrice = unitPrice;
            this.quantity = quantity;
        }

        public UUID getProductId() {
            return productId;
        }

        public void setProductId(UUID productId) {
            this.productId = productId;
        }

        public UUID getSellerId() {
            return sellerId;
        }

        public void setSellerId(UUID sellerId) {
            this.sellerId = sellerId;
        }

        public String getProductName() {
            return productName;
        }

        public void setProductName(String productName) {
            this.productName = productName;
        }

        public BigDecimal getUnitPrice() {
            return unitPrice;
        }

        public void setUnitPrice(BigDecimal unitPrice) {
            this.unitPrice = unitPrice;
        }

        public int getQuantity() {
            return quantity;
        }

        public void setQuantity(int quantity) {
            this.quantity = quantity;
        }
    }
}
