package com.virtue.people.domain.staff;

import com.virtue.people.domain.person.ActivationStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * The employee role a person plays in this gym.
 *
 * <p>Deactivating one removes that person's access to Virtue, by way of the
 * event Auth consumes to destroy their credential and revoke their sessions
 * (spec FR-025, 001 FR-221b). This service never writes into Auth and never
 * needs Auth reachable to do it.
 *
 * <p>There is no way to remove an employee profile from a person: deactivation
 * is the only exit, so the employment record survives (spec FR-026).
 */
@Entity
@Table(name = "staff")
public class Staff {

    @Id
    private UUID id;

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "position_id", nullable = false)
    private UUID positionId;

    /** Crosses into Organization: an identifier, never a foreign key. */
    @Column(name = "main_branch_id")
    private UUID mainBranchId;

    @Column(name = "hire_date")
    private LocalDate hireDate;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ActivationStatus status;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Staff() {
    }

    public static Staff hire(UUID tenantId, UUID userId, UUID positionId, LocalDate hireDate,
            UUID mainBranchId) {
        Staff staff = new Staff();
        staff.id = UUID.randomUUID();
        staff.tenantId = tenantId;
        staff.userId = userId;
        staff.positionId = positionId;
        staff.hireDate = hireDate;
        staff.mainBranchId = mainBranchId;
        staff.status = ActivationStatus.ACTIVE;
        staff.createdAt = Instant.now();
        staff.updatedAt = staff.createdAt;
        return staff;
    }

    public void update(UUID positionId, LocalDate hireDate) {
        if (positionId != null) {
            this.positionId = positionId;
        }
        if (hireDate != null) {
            this.hireDate = hireDate;
        }
        touch();
    }

    /** Validated against Organization before it reaches here (spec FR-031). */
    public void assignMainBranch(UUID branchId) {
        this.mainBranchId = branchId;
        touch();
    }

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

    public UUID getUserId() {
        return userId;
    }

    public UUID getPositionId() {
        return positionId;
    }

    public UUID getMainBranchId() {
        return mainBranchId;
    }

    public LocalDate getHireDate() {
        return hireDate;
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
