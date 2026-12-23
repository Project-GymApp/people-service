package com.virtue.people.api.error;

import java.net.URI;

public final class ErrorTypes {

    private static final String BASE = "https://virtue.app/errors/";

    public static final URI VALIDATION_FAILED = URI.create(BASE + "validation-failed");
    public static final URI NOT_FOUND = URI.create(BASE + "not-found");
    public static final URI CONFLICT = URI.create(BASE + "conflict");

    public static final URI ALREADY_REGISTERED = URI.create(BASE + "already-registered");

    public static final URI POSITION_NAME_TAKEN = URI.create(BASE + "position-name-taken");
    public static final URI FIELD_NAME_TAKEN = URI.create(BASE + "field-name-taken");
    public static final URI PROFILE_ALREADY_EXISTS = URI.create(BASE + "profile-already-exists");
    public static final URI RULE_VIOLATED = URI.create(BASE + "rule-violated");
    public static final URI PRECONDITION_FAILED = URI.create(BASE + "precondition-failed");
    public static final URI FORBIDDEN = URI.create(BASE + "forbidden");
    public static final URI NO_TENANT_CONTEXT = URI.create(BASE + "no-tenant-context");
    public static final URI DEPENDENCY_UNAVAILABLE = URI.create(BASE + "dependency-unavailable");

    public static final URI PAGE_NOT_FOUND = URI.create(BASE + "page-not-found");
    public static final URI UNDER_AGE = URI.create(BASE + "under-age");
    public static final URI PRIVACY_VERSION_STALE = URI.create(BASE + "privacy-version-stale");
    public static final URI CORRECTION_CLOSED = URI.create(BASE + "correction-closed");
    public static final URI NO_DOCUMENT = URI.create(BASE + "no-document");
    public static final URI RATE_LIMITED = URI.create(BASE + "rate-limited");

    private ErrorTypes() {
    }
}
