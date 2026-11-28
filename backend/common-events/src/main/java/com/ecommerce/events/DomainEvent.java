package com.ecommerce.events;

import java.time.Instant;
import java.util.UUID;

public interface DomainEvent {
    UUID eventId();
    String eventType();
    int eventVersion();
    Instant occurredAt();
    String aggregateType();
    String aggregateId();
    UUID correlationId();
    UUID causationId();
}
