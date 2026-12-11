package com.virtue.people.api.error;

import java.net.URI;
import org.springframework.http.HttpStatus;

/**
 * There is deliberately no "belongs to another tenant" case: that must be
 * indistinguishable from not existing, so it raises {@link #notFound} like any
 * other miss.
 */
public class ApiException extends RuntimeException {

    private final HttpStatus status;
    private final URI type;
    private final String title;

    public ApiException(HttpStatus status, URI type, String title, String detail) {
        super(detail);
        this.status = status;
        this.type = type;
        this.title = title;
    }

    public static ApiException notFound(String what) {
        return new ApiException(HttpStatus.NOT_FOUND, ErrorTypes.NOT_FOUND, "Not found",
                what + " was not found.");
    }

    public static ApiException conflict(URI type, String title, String detail) {
        return new ApiException(HttpStatus.CONFLICT, type, title, detail);
    }

    public static ApiException ruleViolated(String detail) {
        return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, ErrorTypes.RULE_VIOLATED,
                "Business rule violated", detail);
    }

    /** The record changed since the caller read it: their {@code If-Match} names an older version. */
    public static ApiException preconditionFailed(String what) {
        return new ApiException(HttpStatus.PRECONDITION_FAILED, ErrorTypes.PRECONDITION_FAILED,
                "Changed since read", what + " changed since it was read. Read it again before writing.");
    }

    public static ApiException dependencyUnavailable(String detail) {
        return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, ErrorTypes.DEPENDENCY_UNAVAILABLE,
                "Dependency unavailable", detail);
    }

    public HttpStatus status() {
        return status;
    }

    public URI type() {
        return type;
    }

    public String title() {
        return title;
    }
}
