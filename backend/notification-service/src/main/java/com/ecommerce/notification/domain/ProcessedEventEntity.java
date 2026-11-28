package com.ecommerce.notification.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "processed_events")
public class ProcessedEventEntity {

    @Id
    @Column(name = "event_id")
    private UUID eventId;

    @Column(name = "handler_name", nullable = false, length = 100)
    private String handlerName;

    @Column(name = "processed_at", nullable = false)
    private Instant processedAt;

    public ProcessedEventEntity() {
    }

    public ProcessedEventEntity(UUID eventId, String handlerName, Instant processedAt) {
        this.eventId = eventId;
        this.handlerName = handlerName;
        this.processedAt = processedAt;
    }

    public UUID getEventId() {
        return eventId;
    }

    public String getHandlerName() {
        return handlerName;
    }

    public Instant getProcessedAt() {
        return processedAt;
    }
}
