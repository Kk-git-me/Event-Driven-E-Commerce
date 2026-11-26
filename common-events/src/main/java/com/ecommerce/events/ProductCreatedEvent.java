package com.ecommerce.events;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record ProductCreatedEvent(
        UUID eventId,
        String eventType,
        int eventVersion,
        Instant occurredAt,
        String aggregateType,
        String aggregateId,
        UUID correlationId,
        UUID causationId,
        UUID productId,
        UUID sellerId,
        String name,
        BigDecimal price,
        String status
) implements DomainEvent {

    public ProductCreatedEvent(UUID productId, UUID sellerId, String name, BigDecimal price, String status) {
        this(
                UUID.randomUUID(),
                "ProductCreated",
                1,
                Instant.now(),
                "product",
                productId.toString(),
                UUID.randomUUID(),
                null,
                productId,
                sellerId,
                name,
                price,
                status
        );
    }
}
