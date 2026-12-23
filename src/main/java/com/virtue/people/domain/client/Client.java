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
import java.time.temporal.ChronoUnit;
import java.util.UUID;

@Entity
@Table(name = "clients")
public class Client {

    @Id
    private UUID id;

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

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

    @Enumerated(EnumType.STRING)
    @Column(name = "registered_by", nullable = false)
    private RegisteredBy registeredBy = RegisteredBy.STAFF;

    @Column(name = "privacy_version")
    private String privacyVersion;

    @Column(name = "privacy_accepted_at")
    private Instant privacyAcceptedAt;

    @Column(name = "document_match_user_id")
    private UUID documentMatchUserId;

    @Column(name = "document_checked_at")
    private Instant documentCheckedAt;

    @Column(name = "document_checked_by_staff_id")
    private UUID documentCheckedByStaffId;

    @Column(name = "enrolled_at")
    private Instant enrolledAt;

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

    public static Client registerThemself(UUID tenantId, UUID userId, UUID mainBranchId,
            String privacyVersion, Instant privacyAcceptedAt, UUID documentMatchUserId) {
        Client client = register(tenantId, userId, mainBranchId, null, null, null);
        client.registeredBy = RegisteredBy.SELF;
        client.privacyVersion = privacyVersion;
        client.privacyAcceptedAt = privacyAcceptedAt;
        client.documentMatchUserId = documentMatchUserId;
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

    public RegisteredBy getRegisteredBy() {
        return registeredBy;
    }

    public void checkDocument(UUID staffId) {
        this.documentCheckedAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
        this.documentCheckedByStaffId = staffId;
        this.documentMatchUserId = null;
    }

    public Instant getDocumentCheckedAt() {
        return documentCheckedAt;
    }

    public UUID getDocumentCheckedByStaffId() {
        return documentCheckedByStaffId;
    }

    public UUID getDocumentMatchUserId() {
        return documentMatchUserId;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
