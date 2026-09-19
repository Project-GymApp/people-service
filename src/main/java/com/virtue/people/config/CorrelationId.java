package com.virtue.people.config;

import org.slf4j.MDC;

/** Access to the correlation id for the request being served. */
public final class CorrelationId {

    public static final String MDC_KEY = "correlationId";
    public static final String HEADER = "X-Correlation-Id";
    public static final String TRACEPARENT = "traceparent";

    private CorrelationId() {
    }

    public static String current() {
        String value = MDC.get(MDC_KEY);
        return value != null ? value : "none";
    }
}
