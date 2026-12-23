package com.virtue.people.domain.registration;

import java.util.Map;

public record NewRegistration(
        String firstName,
        String lastName,
        String documentType,
        String documentNumber,
        String birthDate,
        String email,
        String phone,
        Map<String, String> fields,
        String planId,
        String branchId,
        String privacyVersion,
        Boolean privacyAccepted) {

    @Override
    public String toString() {
        return "NewRegistration";
    }
}
