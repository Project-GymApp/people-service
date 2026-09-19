package com.virtue.people.domain.person;

import com.virtue.people.api.error.ApiException;
import com.virtue.people.api.error.ErrorTypes;
import org.springframework.dao.DataIntegrityViolationException;

/**
 * Turns a unique-index violation into a refusal that discloses nothing.
 *
 * <p>Within a gym, telling a receptionist "this person is already registered" is
 * the useful answer. Across gyms it must be impossible to learn anything at all,
 * and the indexes make that structural: every one of them is led by
 * {@code tenant_id}, so a person in another gym cannot collide with this one and
 * there is no cross-tenant case for this class to leak (research R-003).
 *
 * <p>The message therefore never names the existing record. Handing one staff
 * member another person's identifiers is its own small disclosure, and it is not
 * needed: the person is right there to be searched for.
 */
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
