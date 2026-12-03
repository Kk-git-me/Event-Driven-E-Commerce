package com.ecommerce.events;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record FulfillmentRejectedEvent(
        UUID eventId,
        String eventType,
        int eventVersion,
        Instant occurredAt,
        String aggregateType,
        String aggregateId,
        UUID correlationId,
        UUID causationId,
        UUID fulfillmentId,
        UUID orderId,
        UUID buyerId,
        UUID sellerId,
        BigDecimal refundAmount,
        String reason,
        List<RejectedItem> items
) implements DomainEvent {

    public record RejectedItem(
            UUID productId,
            int quantity
    ) {}
}
