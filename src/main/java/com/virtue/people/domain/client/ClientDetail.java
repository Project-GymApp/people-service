package com.virtue.people.domain.client;

import com.virtue.people.domain.person.ActivationStatus;
import com.virtue.people.domain.person.Person;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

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
        RegisteredBy registeredBy,
        Instant registeredAt,
        Instant documentCheckedAt,
        UUID documentCheckedByStaffId,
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
                client.getRegistrationDate(), client.getRegisteredBy(), client.getCreatedAt(),
                client.getDocumentCheckedAt(), client.getDocumentCheckedByStaffId(), client.getEmergencyContactName(),
                client.getEmergencyContactPhone(), client.getNotes(), new TreeMap<>(customFields));
    }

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
