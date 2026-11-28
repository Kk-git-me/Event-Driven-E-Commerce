package com.ecommerce.payment.domain;

import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "payment_webhooks")
public class PaymentWebhookEntity {

    @Id
    private UUID id;

    @Column(name = "webhook_event_id", nullable = false, unique = true)
    private String webhookEventId;

    @Column(name = "signature", nullable = false)
    private String signature;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "payload", nullable = false, columnDefinition = "jsonb")
    private String payload;

    @Column(name = "processed", nullable = false)
    private boolean processed;

    @Column(name = "received_at", nullable = false)
    private Instant receivedAt;

    public PaymentWebhookEntity() {
    }

    public PaymentWebhookEntity(UUID id, String webhookEventId, String signature, String payload, boolean processed, Instant receivedAt) {
        this.id = id;
        this.webhookEventId = webhookEventId;
        this.signature = signature;
        this.payload = payload;
        this.processed = processed;
        this.receivedAt = receivedAt;
    }

    public UUID getId() {
        return id;
    }

    public String getWebhookEventId() {
        return webhookEventId;
    }

    public String getSignature() {
        return signature;
    }

    public String getPayload() {
        return payload;
    }

    public boolean isProcessed() {
        return processed;
    }

    public void setProcessed(boolean processed) {
        this.processed = processed;
    }

    public Instant getReceivedAt() {
        return receivedAt;
    }
}
