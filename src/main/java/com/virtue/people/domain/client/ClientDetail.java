package com.virtue.people.domain.client;

import com.virtue.people.domain.person.ActivationStatus;
import com.virtue.people.domain.person.Person;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/**
 * A client as the gym's own staff see them, through the tenant-facing API.
 *
 * <p>Deliberately not what the internal contracts return: those carry identity,
 * status, display name and branch only. A receptionist looking at
 * a member's record needs their contact details; another service validating an
 * enrollment does not, and giving it them anyway is how personal data spreads
 * across a platform one convenience at a time.
 *
 * <p>{@code customFields} are the gym's own fields, by internal name (012): the
 * record and its edit form need them, and {@code clients.read} is what the front
 * desk holds, not {@code users.read}.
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
        String notes,
        Map<String, String> customFields) {

    public static ClientDetail of(Client client, Person person, Map<String, String> customFields) {
        return new ClientDetail(
                client.getId(), person.getId(),
                person.getDocumentType(), person.getDocumentNumber(),
                person.getFirstName(), person.getLastName(), person.getBirthDate(),
                person.getGender(), person.getEmail(), person.getPhone(),
                person.getAddress(), person.getCity(),
                person.getStatus(), client.getStatus(), client.getMainBranchId(),
                client.getRegistrationDate(), client.getEmergencyContactName(),
                client.getEmergencyContactPhone(), client.getNotes(), new TreeMap<>(customFields));
    }

    /**
     * The version a write's {@code If-Match} must name (012 US2-5): a digest of
     * everything shown, so any change by anyone - person, profile, branch, status
     * or a field answer - makes it stale. Computed, never stored: no migration,
     * and it cannot drift from what was read.
     */
    public String etag() {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(toString().getBytes(StandardCharsets.UTF_8));
            return "\"" + HexFormat.of().formatHex(digest, 0, 16) + "\"";
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required of every JVM", e);
        }
    }
}
