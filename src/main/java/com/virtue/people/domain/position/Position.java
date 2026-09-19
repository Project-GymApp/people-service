package com.virtue.people.domain.position;

import com.virtue.people.domain.person.ActivationStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * A job title: trainer, receptionist, administrator.
 *
 * <p>It names an organizational function and grants nothing. Changing an
 * employee's job title changes nothing about what they may do in Virtue, because
 * authorization is roles and permissions and those belong to the Auth Service
 * (spec FR-021, Constitution IX).
 */
@Entity
@Table(name = "positions")
public class Position {

    @Id
    private UUID id;

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;

    @Column(nullable = false)
    private String name;

    private String description;

    private String department;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ActivationStatus status;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Position() {
    }

    public static Position create(UUID tenantId, String name, String description,
            String department) {
        Position position = new Position();
        position.id = UUID.randomUUID();
        position.tenantId = tenantId;
        position.name = name.trim();
        position.description = description;
        position.department = department;
        position.status = ActivationStatus.ACTIVE;
        position.createdAt = Instant.now();
        position.updatedAt = position.createdAt;
        return position;
    }

    public void update(String name, String description, String department) {
        if (name != null) {
            this.name = name.trim();
        }
        if (description != null) {
            this.description = description;
        }
        if (department != null) {
            this.department = department;
        }
        touch();
    }

    /** Employees already holding it keep it; only new assignments are refused. */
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

    public String getDescription() {
        return description;
    }

    public String getDepartment() {
        return department;
    }

    public ActivationStatus getStatus() {
        return status;
    }

    public boolean isActive() {
        return status == ActivationStatus.ACTIVE;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
