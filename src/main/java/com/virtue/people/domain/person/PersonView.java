package com.virtue.people.domain.person;

import java.time.LocalDate;
import java.util.UUID;

/**
 * A person and the roles they play in this gym.
 *
 * <p>The one view that shows both profiles at once, because this is where the
 * question "is this the same María?" is answered. Custom field values are not
 * here: they are fetched with the fields that define them, and they never travel
 * anywhere else (spec FR-046).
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
        Profile staff) {

    /** Present when the person plays that role; null when they do not. */
    public record Profile(UUID profileId, ActivationStatus status, UUID mainBranchId) {
    }
}
