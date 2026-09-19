package com.virtue.people.domain.field;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * What one person answered for one gym-defined field.
 *
 * <p>Stored as text with the type asserted on write. A gym-defined value is read
 * back as a labelled string in a form; it is never joined, aggregated or sorted
 * on, and the moment one needs to be, that is a product decision rather than a
 * storage one.
 *
 * <p>This is personal data, and the most easily forgotten kind — it never
 * appears in a contract response, an event payload, a log or a trace
 * (spec FR-046).
 */
@Entity
@Table(name = "user_field_values")
public class PersonFieldValue {

    @Id
    private UUID id;

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "user_field_id", nullable = false)
    private UUID fieldId;

    private String value;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected PersonFieldValue() {
    }

    public static PersonFieldValue record(UUID tenantId, UUID userId, UUID fieldId, String value) {
        PersonFieldValue recorded = new PersonFieldValue();
        recorded.id = UUID.randomUUID();
        recorded.tenantId = tenantId;
        recorded.userId = userId;
        recorded.fieldId = fieldId;
        recorded.value = value;
        recorded.createdAt = Instant.now();
        recorded.updatedAt = recorded.createdAt;
        return recorded;
    }

    /** Replaces the answer: a person holds at most one per field (FR-041). */
    public void change(String value) {
        this.value = value;
        this.updatedAt = Instant.now();
    }

    public UUID getId() {
        return id;
    }

    public UUID getTenantId() {
        return tenantId;
    }

    public UUID getUserId() {
        return userId;
    }

    public UUID getFieldId() {
        return fieldId;
    }

    public String getValue() {
        return value;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
