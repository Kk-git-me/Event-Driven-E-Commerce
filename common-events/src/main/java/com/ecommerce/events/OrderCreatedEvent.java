package com.ecommerce.events;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record OrderCreatedEvent(
        UUID eventId,
        String eventType,
        int eventVersion,
        Instant occurredAt,
        String aggregateType,
        String aggregateId,
        UUID correlationId,
        UUID causationId,
        UUID orderId,
        UUID buyerId,
        BigDecimal totalAmount,
        String status,
        List<OrderItemPayload> items
) implements DomainEvent {

    public record OrderItemPayload(
            UUID productId,
            UUID sellerId,
            String productName,
            BigDecimal unitPrice,
            int quantity
    ) {}
}
