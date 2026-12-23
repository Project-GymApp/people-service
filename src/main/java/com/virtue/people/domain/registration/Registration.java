package com.virtue.people.domain.registration;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "registrations")
public class Registration {

    static final Duration LIFE = Duration.ofHours(24);
    static final Duration REPEATABLE = Duration.ofMinutes(15);

    enum State {
        PENDING,
        CONFIRMED
    }

    @Id
    private UUID id;

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;

    @Column(name = "gym_name", nullable = false)
    private String gymName;

    @Column(name = "gym_slug", nullable = false)
    private String gymSlug;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private State state;

    private String email;

    @Column(name = "first_name")
    private String firstName;

    @Column(name = "last_name")
    private String lastName;

    @Column(name = "document_type")
    private String documentType;

    @Column(name = "document_number")
    private String documentNumber;

    @Column(name = "birth_date")
    private LocalDate birthDate;

    private String phone;

    @JdbcTypeCode(SqlTypes.JSON)
    private Map<String, String> fields;

    @Column(name = "plan_id")
    private UUID planId;

    @Column(name = "branch_id")
    private UUID branchId;

    @Column(name = "privacy_version", nullable = false)
    private String privacyVersion;

    @Column(name = "privacy_accepted_at", nullable = false)
    private Instant privacyAcceptedAt;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "link_hash", nullable = false)
    private String linkHash;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "correction_hash")
    private String correctionHash;

    @Column(name = "client_id")
    private UUID clientId;

    @Column(name = "confirmed_at")
    private Instant confirmedAt;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected Registration() {
    }

    static Registration waiting(ShownGym gym, RegistrationDetails details, String privacyVersion,
            String linkHash, String correctionHash, Instant now) {
        Registration registration = new Registration();
        registration.id = UUID.randomUUID();
        registration.tenantId = gym.tenantId();
        registration.gymName = gym.name();
        registration.gymSlug = gym.slug();
        registration.state = State.PENDING;
        registration.email = details.email();
        registration.firstName = details.firstName();
        registration.lastName = details.lastName();
        registration.documentType = details.documentType();
        registration.documentNumber = details.documentNumber();
        registration.birthDate = details.birthDate();
        registration.phone = details.phone();
        registration.fields = details.fields();
        registration.planId = details.planId();
        registration.branchId = details.branchId();
        registration.privacyVersion = privacyVersion;
        registration.privacyAcceptedAt = now;
        registration.linkHash = linkHash;
        registration.correctionHash = correctionHash;
        registration.createdAt = now;
        registration.expiresAt = now.plus(LIFE);
        return registration;
    }

    boolean isWaiting(Instant now) {
        return state == State.PENDING && now.isBefore(expiresAt);
    }

    boolean isRepeatable(Instant now) {
        return state == State.CONFIRMED && now.isBefore(confirmedAt.plus(REPEATABLE));
    }

    void sendAgain(String email, String linkHash) {
        this.email = email;
        this.linkHash = linkHash;
    }

    void confirm(UUID clientId, Instant now) {
        this.state = State.CONFIRMED;
        this.clientId = clientId;
        this.confirmedAt = now;
        this.email = null;
        this.firstName = null;
        this.lastName = null;
        this.documentType = null;
        this.documentNumber = null;
        this.birthDate = null;
        this.phone = null;
        this.fields = null;
        this.correctionHash = null;
    }

    UUID getId() {
        return id;
    }

    UUID getTenantId() {
        return tenantId;
    }

    String getGymName() {
        return gymName;
    }

    String getGymSlug() {
        return gymSlug;
    }

    String getEmail() {
        return email;
    }

    String getFirstName() {
        return firstName;
    }

    String getLastName() {
        return lastName;
    }

    String getDocumentType() {
        return documentType;
    }

    String getDocumentNumber() {
        return documentNumber;
    }

    LocalDate getBirthDate() {
        return birthDate;
    }

    String getPhone() {
        return phone;
    }

    Map<String, String> getFields() {
        return fields;
    }

    UUID getPlanId() {
        return planId;
    }

    UUID getBranchId() {
        return branchId;
    }

    String getPrivacyVersion() {
        return privacyVersion;
    }

    Instant getPrivacyAcceptedAt() {
        return privacyAcceptedAt;
    }

    UUID getClientId() {
        return clientId;
    }

    Instant getExpiresAt() {
        return expiresAt;
    }
}
