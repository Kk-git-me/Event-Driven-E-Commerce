package com.ecommerce.events;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record InventoryRejectedEvent(
        UUID eventId,
        String eventType,
        int eventVersion,
        Instant occurredAt,
        String aggregateType,
        String aggregateId,
        UUID correlationId,
        UUID causationId,
        UUID orderId,
        String reason,
        List<UUID> unavailableProductIds
) implements DomainEvent {
}
