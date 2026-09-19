package com.virtue.people.domain.client;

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
 * The gym-member role a person plays in this gym.
 *
 * <p>A client may exist with no enrollment and no membership (spec FR-011): the
 * Virtue document lists registering a client as its own operation, and nothing
 * here references either — they belong to Membership and Billing.
 *
 * <p>Never deleted. A client who leaves becomes inactive and keeps every detail
 * recorded about them, because the gym's history of them is the point.
 */
@Entity
@Table(name = "clients")
public class Client {

    @Id
    private UUID id;

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    /** Crosses into Organization: an identifier, never a foreign key. */
    @Column(name = "main_branch_id")
    private UUID mainBranchId;

    @Column(name = "registration_date", nullable = false)
    private LocalDate registrationDate;

    @Column(name = "emergency_contact_name")
    private String emergencyContactName;

    @Column(name = "emergency_contact_phone")
    private String emergencyContactPhone;

    private String notes;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ActivationStatus status;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Client() {
    }

    public static Client register(UUID tenantId, UUID userId, UUID mainBranchId,
            String emergencyContactName, String emergencyContactPhone, String notes) {
        Client client = new Client();
        client.id = UUID.randomUUID();
        client.tenantId = tenantId;
        client.userId = userId;
        client.mainBranchId = mainBranchId;
        client.registrationDate = LocalDate.now();
        client.emergencyContactName = emergencyContactName;
        client.emergencyContactPhone = emergencyContactPhone;
        client.notes = notes;
        client.status = ActivationStatus.ACTIVE;
        client.createdAt = Instant.now();
        client.updatedAt = client.createdAt;
        return client;
    }

    public void update(String emergencyContactName, String emergencyContactPhone, String notes) {
        if (emergencyContactName != null) {
            this.emergencyContactName = emergencyContactName;
        }
        if (emergencyContactPhone != null) {
            this.emergencyContactPhone = emergencyContactPhone;
        }
        if (notes != null) {
            this.notes = notes;
        }
        touch();
    }

    /** Validated against Organization before it reaches here (spec FR-031). */
    public void assignMainBranch(UUID branchId) {
        this.mainBranchId = branchId;
        touch();
    }

    /**
     * The client leaves the gym. Nothing is deleted, and nothing owned by another
     * service is touched: this service publishes the fact and does nothing else
     * (spec FR-014).
     */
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

    public UUID getMainBranchId() {
        return mainBranchId;
    }

    public LocalDate getRegistrationDate() {
        return registrationDate;
    }

    public String getEmergencyContactName() {
        return emergencyContactName;
    }

    public String getEmergencyContactPhone() {
        return emergencyContactPhone;
    }

    public String getNotes() {
        return notes;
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
