package com.ecommerce.events;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record InventoryReservedEvent(
        UUID eventId,
        String eventType,
        int eventVersion,
        Instant occurredAt,
        String aggregateType,
        String aggregateId,
        UUID correlationId,
        UUID causationId,
        UUID orderId,
        UUID reservationId,
        List<ReservedItem> items
) implements DomainEvent {

    public record ReservedItem(
            UUID productId,
            int quantity
    ) {}
}
