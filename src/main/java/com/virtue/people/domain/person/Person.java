package com.virtue.people.domain.person;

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
 * Someone a gym knows: the authority for who a person is within one tenant.
 *
 * <p>This class holds no credential material of any kind and may never hold any.
 * The Auth Service owns how a person proves who they are (spec FR-004, 001
 * FR-284), and {@code NoCredentialMaterialTest} fails the build if a field
 * resembling one appears here.
 *
 * <p>Mapped to {@code users}, the name the source ERD gives it; the business
 * calls it a person. data-model.md carries the mapping.
 */
@Entity
@Table(name = "users")
public class Person {

    @Id
    private UUID id;

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;

    @Column(name = "document_type")
    private String documentType;

    @Column(name = "document_number")
    private String documentNumber;

    @Column(name = "first_name", nullable = false)
    private String firstName;

    @Column(name = "last_name", nullable = false)
    private String lastName;

    @Column(name = "birth_date")
    private LocalDate birthDate;

    private String gender;

    private String email;

    private String phone;

    private String address;

    private String city;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ActivationStatus status;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Person() {
    }

    public static Person register(UUID tenantId, String documentType, String documentNumber,
            String firstName, String lastName, LocalDate birthDate, String gender,
            String email, String phone, String address, String city) {
        Person person = new Person();
        person.id = UUID.randomUUID();
        person.tenantId = tenantId;
        person.documentType = normalise(documentType);
        person.documentNumber = normalise(documentNumber);
        person.firstName = firstName;
        person.lastName = lastName;
        person.birthDate = birthDate;
        person.gender = gender;
        person.email = normalise(email);
        person.phone = phone;
        person.address = address;
        person.city = city;
        person.status = ActivationStatus.ACTIVE;
        person.createdAt = Instant.now();
        person.updatedAt = person.createdAt;
        return person;
    }

    public void update(String documentType, String documentNumber, String firstName,
            String lastName, LocalDate birthDate, String gender, String email, String phone,
            String address, String city) {
        if (documentType != null) {
            this.documentType = normalise(documentType);
        }
        if (documentNumber != null) {
            this.documentNumber = normalise(documentNumber);
        }
        if (firstName != null) {
            this.firstName = firstName;
        }
        if (lastName != null) {
            this.lastName = lastName;
        }
        if (birthDate != null) {
            this.birthDate = birthDate;
        }
        if (gender != null) {
            this.gender = gender;
        }
        if (email != null) {
            this.email = normalise(email);
        }
        if (phone != null) {
            this.phone = phone;
        }
        if (address != null) {
            this.address = address;
        }
        if (city != null) {
            this.city = city;
        }
        touch();
    }

    /** Both profiles follow in the same transaction — see PersonStatusService. */
    public void deactivate() {
        this.status = ActivationStatus.INACTIVE;
        touch();
    }

    /**
     * Reactivates the person and nobody else. Each profile is reactivated
     * explicitly, so someone returning as a member does not silently regain
     * employment and, through it, access to Virtue (spec FR-009b).
     */
    public void activate() {
        this.status = ActivationStatus.ACTIVE;
        touch();
    }

    public String displayName() {
        return firstName + " " + lastName;
    }

    private static String normalise(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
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

    public String getDocumentType() {
        return documentType;
    }

    public String getDocumentNumber() {
        return documentNumber;
    }

    public String getFirstName() {
        return firstName;
    }

    public String getLastName() {
        return lastName;
    }

    public LocalDate getBirthDate() {
        return birthDate;
    }

    public String getGender() {
        return gender;
    }

    public String getEmail() {
        return email;
    }

    public String getPhone() {
        return phone;
    }

    public String getAddress() {
        return address;
    }

    public String getCity() {
        return city;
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
