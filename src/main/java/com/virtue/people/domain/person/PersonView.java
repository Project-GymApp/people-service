package com.virtue.people.domain.person;

import java.time.LocalDate;
import java.util.UUID;

/**
 * A person and the roles they play in this gym.
 *
 * <p>The one view that shows both profiles at once, because this is where the
 * question "is this the same María?" is answered. It carries the gym's own field
 * answers too — this is the tenant-facing surface, and the staff member looking
 * at it is the person who recorded them. They never travel further: no contract
 * response and no event payload carries one (spec FR-046).
 */
public record PersonView(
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
        ActivationStatus status,
        Profile client,
        Profile staff,
        java.util.Map<String, String> customFields) {

    /** Present when the person plays that role; null when they do not. */
    public record Profile(UUID profileId, ActivationStatus status, UUID mainBranchId) {
    }
}
