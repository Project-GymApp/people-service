package com.virtue.people.domain.person;

import java.time.LocalDate;
import java.util.UUID;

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

    public record Profile(UUID profileId, ActivationStatus status, UUID mainBranchId) {
    }
}
