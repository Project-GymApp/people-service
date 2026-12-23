package com.virtue.people.api.error;

import org.springframework.http.HttpStatus;

public class TooManyRequests extends ApiException {

    private final long retryAfterSeconds;

    public TooManyRequests(long retryAfterSeconds) {
        super(HttpStatus.TOO_MANY_REQUESTS, ErrorTypes.RATE_LIMITED, "Too many requests", "Try again later.");
        this.retryAfterSeconds = retryAfterSeconds;
    }

    public long retryAfterSeconds() {
        return retryAfterSeconds;
    }
}
