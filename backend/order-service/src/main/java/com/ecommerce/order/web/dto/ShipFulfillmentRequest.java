package com.ecommerce.order.web.dto;

public record ShipFulfillmentRequest(
        String trackingNumber,
        String carrier
) {}
