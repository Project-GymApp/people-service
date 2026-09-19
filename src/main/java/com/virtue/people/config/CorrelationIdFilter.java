package com.virtue.people.config;

import com.virtue.people.security.TenantContext;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Carries the id from an inbound {@code traceparent} so one operation stays
 * traceable across services. Telemetry carries the tenant, never the person.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class CorrelationIdFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
            FilterChain chain) throws ServletException, IOException {
        String correlationId = resolve(request);
        MDC.put(CorrelationId.MDC_KEY, correlationId);
        response.setHeader(CorrelationId.HEADER, correlationId);
        try {
            chain.doFilter(request, response);
        } finally {
            // Cleared so a pooled thread carries nothing into the next request.
            MDC.remove(CorrelationId.MDC_KEY);
            MDC.remove("tenantId");
            TenantContext.clear();
        }
    }

    private String resolve(HttpServletRequest request) {
        String traceparent = request.getHeader(CorrelationId.TRACEPARENT);
        if (traceparent != null && !traceparent.isBlank()) {
            // W3C: version-traceid-spanid-flags
            String[] parts = traceparent.split("-");
            if (parts.length >= 2 && !parts[1].isBlank()) {
                return parts[1];
            }
        }
        String header = request.getHeader(CorrelationId.HEADER);
        if (header != null && !header.isBlank()) {
            return header;
        }
        return UUID.randomUUID().toString();
    }
}
