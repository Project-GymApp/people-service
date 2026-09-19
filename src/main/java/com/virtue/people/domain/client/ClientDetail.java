package com.virtue.people.domain.client;

import com.virtue.people.domain.person.ActivationStatus;
import com.virtue.people.domain.person.Person;
import java.time.LocalDate;
import java.util.UUID;

/**
 * A client as the gym's own staff see them, through the tenant-facing API.
 *
 * <p>Deliberately not what the internal contracts return: those carry identity,
 * status, display name and branch only (spec FR-093). A receptionist looking at
 * a member's record needs their contact details; another service validating an
 * enrollment does not, and giving it them anyway is how personal data spreads
 * across a platform one convenience at a time.
 */
public record ClientDetail(
        UUID clientId,
        UUID userId,
        String documentType,
        String documentNumber,
        String firstName,
        String lastName,
        LocalDate birthDate,
        String gender,
        String email,
        String phone,
        String address,
        String city,
        ActivationStatus personStatus,
        ActivationStatus status,
        UUID mainBranchId,
        LocalDate registrationDate,
        String emergencyContactName,
        String emergencyContactPhone,
        String notes) {

    public static ClientDetail of(Client client, Person person) {
        return new ClientDetail(
                client.getId(), person.getId(),
                person.getDocumentType(), person.getDocumentNumber(),
                person.getFirstName(), person.getLastName(), person.getBirthDate(),
                person.getGender(), person.getEmail(), person.getPhone(),
                person.getAddress(), person.getCity(),
                person.getStatus(), client.getStatus(), client.getMainBranchId(),
                client.getRegistrationDate(), client.getEmergencyContactName(),
                client.getEmergencyContactPhone(), client.getNotes());
    }
}
