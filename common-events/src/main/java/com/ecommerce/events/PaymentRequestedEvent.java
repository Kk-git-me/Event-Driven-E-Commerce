package com.ecommerce.events;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record PaymentRequestedEvent(
        UUID eventId,
        String eventType,
        int eventVersion,
        Instant occurredAt,
        String aggregateType,
        String aggregateId,
        UUID correlationId,
        UUID causationId,
        UUID orderId,
        UUID paymentId,
        BigDecimal amount,
        String currency,
        String idempotencyKey
) implements DomainEvent {
}
