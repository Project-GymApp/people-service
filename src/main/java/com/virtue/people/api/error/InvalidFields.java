package com.virtue.people.api.error;

import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;

public class InvalidFields extends ApiException {

    private final List<String> errors;

    public InvalidFields(Map<String, String> problems) {
        super(HttpStatus.BAD_REQUEST, ErrorTypes.VALIDATION_FAILED, "Validation failed",
                "One or more fields are invalid.");
        this.errors = problems.entrySet().stream().map(p -> p.getKey() + ": " + p.getValue()).toList();
    }

    public List<String> errors() {
        return errors;
    }
}
