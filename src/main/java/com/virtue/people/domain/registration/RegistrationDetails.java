package com.virtue.people.domain.registration;

import com.virtue.people.api.error.InvalidFields;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.regex.Pattern;

record RegistrationDetails(
        String firstName,
        String lastName,
        String documentType,
        String documentNumber,
        LocalDate birthDate,
        String email,
        String phone,
        Map<String, String> fields,
        UUID planId,
        UUID branchId) {

    private static final Pattern NAME = Pattern.compile("(?=.*\\p{L})(?:[\\p{L}\\p{M} '’-]|\\.(?= |$)){1,100}");
    private static final Pattern DOCUMENT = Pattern.compile("[A-Za-z0-9-]{3,50}");
    private static final Pattern PHONE = Pattern.compile("(?=(?:\\D*\\d){7})\\+?[0-9 ()-]{7,40}");
    private static final Pattern EMAIL = Pattern.compile(
            "[A-Za-z0-9.!#$%&'*+/=?^_`{|}~-]{1,64}@[A-Za-z0-9-]{1,63}(?:\\.[A-Za-z0-9-]{1,63})+");
    private static final List<String> DOCUMENT_TYPES = List.of("CC", "CE", "PA", "TI");
    private static final LocalDate EARLIEST_BIRTH = LocalDate.of(1900, 1, 1);
    private static final int ANSWER_LENGTH = 500;

    static RegistrationDetails of(NewRegistration sent, Map<String, String> answers,
            Map<String, String> answerProblems, List<UUID> activeBranchIds, LocalDate today) {
        Map<String, String> problems = new TreeMap<>();
        String firstName = matching("firstName", sent.firstName(), NAME, problems);
        String lastName = matching("lastName", sent.lastName(), NAME, problems);
        String documentNumber = matching("documentNumber",
                sent.documentNumber() == null ? null : sent.documentNumber().replaceAll("[.\\s]", ""),
                DOCUMENT, problems);
        String email = email("email", sent.email(), problems);
        String phone = matching("phone", sent.phone(), PHONE, problems);
        if (sent.documentType() == null || !DOCUMENT_TYPES.contains(sent.documentType())) {
            problems.put("documentType", "must be one of " + String.join(", ", DOCUMENT_TYPES));
        }
        LocalDate birthDate = birthDate(sent.birthDate(), today, problems);
        if (!Boolean.TRUE.equals(sent.privacyAccepted())) {
            problems.put("privacyAccepted", "must be accepted");
        }
        answers.forEach((name, answer) -> {
            if (answer.length() > ANSWER_LENGTH) {
                problems.put("fields." + name, "must have at most " + ANSWER_LENGTH + " characters");
            }
        });
        answerProblems.forEach((name, problem) -> problems.put("fields." + name, problem));
        if (!problems.isEmpty()) {
            throw new InvalidFields(problems);
        }
        UUID branchId = hint(sent.branchId());
        return new RegistrationDetails(firstName, lastName, sent.documentType(), documentNumber, birthDate,
                email, phone, answers, hint(sent.planId()), branchId != null && activeBranchIds.contains(branchId) ? branchId : null);
    }

    static String correctedEmail(String email) {
        Map<String, String> problems = new TreeMap<>();
        String checked = email("email", email, problems);
        if (!problems.isEmpty()) {
            throw new InvalidFields(problems);
        }
        return checked;
    }

    private static String email(String field, String value, Map<String, String> problems) {
        String email = matching(field, value, EMAIL, problems);
        if (email != null && email.length() > 320) {
            problems.put(field, "is not valid");
        }
        return email;
    }

    private static String matching(String field, String value, Pattern pattern, Map<String, String> problems) {
        String stripped = value == null ? "" : value.strip();
        if (stripped.isEmpty()) {
            problems.put(field, "is required");
            return null;
        }
        if (!pattern.matcher(stripped).matches()) {
            problems.put(field, "is not valid");
            return null;
        }
        return stripped;
    }

    private static LocalDate birthDate(String value, LocalDate today, Map<String, String> problems) {
        try {
            LocalDate date = LocalDate.parse(value == null ? "" : value.strip());
            if (!date.isBefore(EARLIEST_BIRTH) && !date.isAfter(today)) {
                return date;
            }
        } catch (DateTimeParseException e) {
            problems.put("birthDate", value == null || value.isBlank() ? "is required" : "is not valid");
            return null;
        }
        problems.put("birthDate", "is not valid");
        return null;
    }

    private static UUID hint(String value) {
        try {
            return value == null ? null : UUID.fromString(value);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    @Override
    public String toString() {
        return "RegistrationDetails";
    }
}
