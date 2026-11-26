package com.ecommerce.events;

import java.time.Instant;
import java.util.UUID;

public record FulfillmentShippedEvent(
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
        UUID sellerId,
        String trackingNumber,
        String carrier
) implements DomainEvent {
}
