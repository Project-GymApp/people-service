package com.virtue.people.domain.field;

import com.virtue.people.domain.person.ActivationStatus;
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

/**
 * A field the gym adds to the person record — a blood type, a referral source, a
 * locker number.
 *
 * <p>The point is that a gym can record what it needs without a product change
 * or a migration per gym (Virtue document section 07, p41). The type set is
 * fixed and small so that a value can actually be validated; without it "data
 * type" is a label and every answer is unchecked free text.
 *
 * <p>Mapped to {@code user_fields}, the ERD's name.
 */
@Entity
@Table(name = "user_fields")
public class PersonField {

    @Id
    private UUID id;

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;

    /** The stable handle a form binds to; the label is what people read. */
    @Column(nullable = false)
    private String name;

    @Column(nullable = false)
    private String label;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private FieldType type;

    @JdbcTypeCode(SqlTypes.JSON)
    private String options;

    @Column(nullable = false)
    private boolean required;

    @Column(nullable = false)
    private boolean visible;

    @Column(nullable = false)
    private boolean editable;

    @Column(name = "display_order")
    private Integer displayOrder;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ActivationStatus status;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected PersonField() {
    }

    public static PersonField define(UUID tenantId, String name, String label, FieldType type,
            String optionsJson, boolean required, boolean visible, boolean editable,
            Integer displayOrder) {
        PersonField field = new PersonField();
        field.id = UUID.randomUUID();
        field.tenantId = tenantId;
        field.name = name.trim();
        field.label = label;
        field.type = type;
        field.options = optionsJson;
        field.required = required;
        field.visible = visible;
        field.editable = editable;
        field.displayOrder = displayOrder;
        field.status = ActivationStatus.ACTIVE;
        field.createdAt = Instant.now();
        field.updatedAt = field.createdAt;
        return field;
    }

    /**
     * The internal name and the type never change: both are what recorded values
     * were validated against, and changing either would reinterpret answers
     * people already gave.
     */
    public void update(String label, Boolean required, Boolean visible, Boolean editable,
            Integer displayOrder) {
        if (label != null) {
            this.label = label;
        }
        if (required != null) {
            this.required = required;
        }
        if (visible != null) {
            this.visible = visible;
        }
        if (editable != null) {
            this.editable = editable;
        }
        if (displayOrder != null) {
            this.displayOrder = displayOrder;
        }
        touch();
    }

    /** Values already recorded survive: they are the gym's data, not the field's. */
    public void deactivate() {
        this.status = ActivationStatus.INACTIVE;
        touch();
    }

    public void activate() {
        this.status = ActivationStatus.ACTIVE;
        touch();
    }

    private void touch() {
        this.updatedAt = Instant.now();
    }

    public UUID getId() {
        return id;
    }

    public UUID getTenantId() {
        return tenantId;
    }

    public String getName() {
        return name;
    }

    public String getLabel() {
        return label;
    }

    public FieldType getType() {
        return type;
    }

    public String getOptions() {
        return options;
    }

    public boolean isRequired() {
        return required;
    }

    public boolean isVisible() {
        return visible;
    }

    public boolean isEditable() {
        return editable;
    }

    public Integer getDisplayOrder() {
        return displayOrder;
    }

    public ActivationStatus getStatus() {
        return status;
    }

    public boolean isActive() {
        return status == ActivationStatus.ACTIVE;
    }
}
