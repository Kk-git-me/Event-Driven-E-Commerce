package com.ecommerce.notification.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "notifications")
public class NotificationEntity {

    @Id
    private UUID id;

    @Column(nullable = false)
    private String recipient;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 50)
    private NotificationChannel channel;

    @Column(name = "template_name", nullable = false, length = 100)
    private String templateName;

    private String subject;

    @Column(columnDefinition = "TEXT", nullable = false)
    private String content;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 50)
    private NotificationStatus status;

    @Column(name = "correlation_id")
    private UUID correlationId;

    @Column(name = "event_id")
    private UUID eventId;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "sent_at")
    private Instant sentAt;

    @OneToMany(mappedBy = "notification", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    private List<NotificationDeliveryAttemptEntity> deliveryAttempts = new ArrayList<>();

    public NotificationEntity() {
    }

    public NotificationEntity(UUID id, String recipient, NotificationChannel channel, String templateName,
                              String subject, String content, NotificationStatus status, UUID correlationId, UUID eventId) {
        this.id = id;
        this.recipient = recipient;
        this.channel = channel;
        this.templateName = templateName;
        this.subject = subject;
        this.content = content;
        this.status = status;
        this.correlationId = correlationId;
        this.eventId = eventId;
        this.createdAt = Instant.now();
    }

    public void addAttempt(NotificationDeliveryAttemptEntity attempt) {
        deliveryAttempts.add(attempt);
        attempt.setNotification(this);
    }

    public UUID getId() {
        return id;
    }

    public String getRecipient() {
        return recipient;
    }

    public NotificationChannel getChannel() {
        return channel;
    }

    public String getTemplateName() {
        return templateName;
    }

    public String getSubject() {
        return subject;
    }

    public String getContent() {
        return content;
    }

    public NotificationStatus getStatus() {
        return status;
    }

    public void setStatus(NotificationStatus status) {
        this.status = status;
    }

    public UUID getCorrelationId() {
        return correlationId;
    }

    public UUID getEventId() {
        return eventId;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getSentAt() {
        return sentAt;
    }

    public void setSentAt(Instant sentAt) {
        this.sentAt = sentAt;
    }

    public List<NotificationDeliveryAttemptEntity> getDeliveryAttempts() {
        return deliveryAttempts;
    }
}
