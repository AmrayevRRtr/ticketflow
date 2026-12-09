package com.ticketflow.booking.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** One row of outbox_events: an event waiting for (or already sent by) OutboxRelay. */
@Entity
@Table(name = "outbox_events")
class OutboxEventEntity {

    @Id
    private UUID id;

    @Column(nullable = false)
    private String topic;

    @Column(name = "message_key", nullable = false)
    private String messageKey;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private String payload;

    @Column(name = "correlation_id")
    private String correlationId;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "published_at")
    private Instant publishedAt;

    protected OutboxEventEntity() {
    }

    OutboxEventEntity(UUID id, String topic, String messageKey, String payload, String correlationId,
                      Instant createdAt) {
        this.id = id;
        this.topic = topic;
        this.messageKey = messageKey;
        this.payload = payload;
        this.correlationId = correlationId;
        this.createdAt = createdAt;
    }

    UUID getId() {
        return id;
    }

    String getTopic() {
        return topic;
    }

    String getPayload() {
        return payload;
    }

    String getCorrelationId() {
        return correlationId;
    }

    Instant getPublishedAt() {
        return publishedAt;
    }
}
