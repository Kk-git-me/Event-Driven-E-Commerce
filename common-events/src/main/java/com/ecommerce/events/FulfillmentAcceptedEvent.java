package com.ecommerce.events;

import java.time.Instant;
import java.util.UUID;

public record FulfillmentAcceptedEvent(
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
        UUID sellerId
) implements DomainEvent {
}
