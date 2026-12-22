package com.virtue.people.domain.person;

import com.virtue.people.api.error.ApiException;
import com.virtue.people.api.error.ErrorTypes;
import org.springframework.dao.DataIntegrityViolationException;

public final class PersonUniqueness {

    private PersonUniqueness() {
    }

    public static ApiException translate(DataIntegrityViolationException cause) {
        String detail = describe(cause);
        return ApiException.conflict(ErrorTypes.ALREADY_REGISTERED, "Already registered", detail);
    }

    private static String describe(DataIntegrityViolationException cause) {
        String message = cause.getMostSpecificCause().getMessage();
        if (message == null) {
            return "Someone with these details is already registered in this gym.";
        }
        if (message.contains("users_tenant_email_key")) {
            return "Someone with that email is already registered in this gym.";
        }
        if (message.contains("users_tenant_document_key")) {
            return "Someone with that document is already registered in this gym.";
        }
        if (message.contains("clients_user_key")) {
            return "That person is already a client of this gym.";
        }
        if (message.contains("staff_user_key")) {
            return "That person is already an employee of this gym.";
        }
        return "Someone with these details is already registered in this gym.";
    }
}
