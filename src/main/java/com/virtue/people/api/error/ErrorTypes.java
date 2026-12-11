package com.virtue.people.api.error;

import java.net.URI;

/** Stable {@code type} URIs for the problem details this service returns. */
public final class ErrorTypes {

    private static final String BASE = "https://virtue.app/errors/";

    public static final URI VALIDATION_FAILED = URI.create(BASE + "validation-failed");
    public static final URI NOT_FOUND = URI.create(BASE + "not-found");
    public static final URI CONFLICT = URI.create(BASE + "conflict");

    /**
     * Someone with this email or document is already registered <em>in this
     * gym</em>. It says nothing else: naming the existing record would hand one
     * staff member another person's identifiers, and any variation by whether
     * the collision was local would disclose a person in another gym.
     */
    public static final URI ALREADY_REGISTERED = URI.create(BASE + "already-registered");

    public static final URI POSITION_NAME_TAKEN = URI.create(BASE + "position-name-taken");
    public static final URI FIELD_NAME_TAKEN = URI.create(BASE + "field-name-taken");
    public static final URI PROFILE_ALREADY_EXISTS = URI.create(BASE + "profile-already-exists");
    public static final URI RULE_VIOLATED = URI.create(BASE + "rule-violated");
    public static final URI PRECONDITION_FAILED = URI.create(BASE + "precondition-failed");
    public static final URI FORBIDDEN = URI.create(BASE + "forbidden");
    public static final URI NO_TENANT_CONTEXT = URI.create(BASE + "no-tenant-context");
    public static final URI DEPENDENCY_UNAVAILABLE = URI.create(BASE + "dependency-unavailable");

    private ErrorTypes() {
    }
}
