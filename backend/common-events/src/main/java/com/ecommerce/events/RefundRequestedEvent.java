package com.ecommerce.events;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record RefundRequestedEvent(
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
        UUID fulfillmentId, // nullable for full order refunds
        BigDecimal amount,
        String currency,
        String idempotencyKey,
        String reason
) implements DomainEvent {
}
