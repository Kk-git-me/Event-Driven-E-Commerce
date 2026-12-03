package com.ecommerce.events;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record RefundCompletedEvent(
        UUID eventId,
        String eventType,
        int eventVersion,
        Instant occurredAt,
        String aggregateType,
        String aggregateId,
        UUID correlationId,
        UUID causationId,
        UUID orderId,
        UUID fulfillmentId,
        UUID refundId,
        UUID paymentId,
        String providerRefundId,
        BigDecimal amount,
        String currency,
        String reason
) implements DomainEvent {
}
