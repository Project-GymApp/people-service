package com.virtue.people.events;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "outbox")
public class OutboxRecord {

    @Id
    private UUID id;

    @Column(name = "tenant_id")
    private UUID tenantId;

    @Column(name = "event_type", nullable = false)
    private String eventType;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Kind kind = Kind.EVENT;

    @JdbcTypeCode(SqlTypes.JSON)
    private String payload;

    @Column(name = "payload_encrypted")
    private byte[] payloadEncrypted;

    private byte[] iv;

    @Column(name = "auth_tag")
    private byte[] authTag;

    @Column(name = "expires_at")
    private Instant expiresAt;

    @Column(name = "occurred_at", nullable = false)
    private Instant occurredAt;

    @Column(name = "published_at")
    private Instant publishedAt;

    @Column(nullable = false)
    private int attempts;

    public enum Kind {
        EVENT,
        DELIVERY
    }

    protected OutboxRecord() {
    }

    OutboxRecord(UUID id, UUID tenantId, String eventType, String payload, Instant occurredAt) {
        this.id = id;
        this.tenantId = tenantId;
        this.eventType = eventType;
        this.payload = payload;
        this.occurredAt = occurredAt;
        this.attempts = 0;
    }

    static OutboxRecord delivery(UUID id, UUID tenantId, String eventType, DeliveryCipher.Sealed sealed,
            Instant expiresAt, Instant occurredAt) {
        OutboxRecord record = new OutboxRecord(id, tenantId, eventType, null, occurredAt);
        record.kind = Kind.DELIVERY;
        record.payloadEncrypted = sealed.ciphertext();
        record.iv = sealed.iv();
        record.authTag = sealed.authTag();
        record.expiresAt = expiresAt;
        return record;
    }

    DeliveryCipher.Sealed sealed() {
        return new DeliveryCipher.Sealed(payloadEncrypted, iv, authTag);
    }

    public Kind getKind() {
        return kind;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public UUID getId() {
        return id;
    }

    public UUID getTenantId() {
        return tenantId;
    }

    public String getEventType() {
        return eventType;
    }

    public String getPayload() {
        return payload;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }

    public Instant getPublishedAt() {
        return publishedAt;
    }

    public int getAttempts() {
        return attempts;
    }

    public void markPublished(Instant when) {
        this.publishedAt = when;
        this.payloadEncrypted = null;
        this.iv = null;
        this.authTag = null;
    }

    public void recordAttempt() {
        this.attempts++;
    }
}
