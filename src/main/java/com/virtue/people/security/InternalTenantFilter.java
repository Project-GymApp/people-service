package com.virtue.people.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
public class InternalTenantFilter extends OncePerRequestFilter {

    public static final String TENANT_HEADER = "X-Virtue-Tenant-Id";

    private static final String RESOLVE_LOGIN = "/internal/v1/people/resolve-login";

    private void refuse(HttpServletResponse response, String detail) throws IOException {
        response.setStatus(HttpServletResponse.SC_BAD_REQUEST);
        response.setContentType("application/problem+json");
        response.getWriter().write("{\"type\":\"https://virtue.app/errors/validation-failed\","
                + "\"title\":\"Missing tenant\",\"status\":400,\"detail\":\"" + detail + "\"}");
        response.getWriter().flush();
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
            FilterChain chain) throws ServletException, IOException {
        String path = request.getRequestURI();
        if (!path.startsWith("/internal/v1/") || path.equals(RESOLVE_LOGIN)) {
            chain.doFilter(request, response);
            return;
        }

        String header = request.getHeader(TENANT_HEADER);
        if (header == null || header.isBlank()) {
            refuse(response, TENANT_HEADER + " is required on internal calls.");
            return;
        }

        UUID tenantId;
        try {
            tenantId = UUID.fromString(header);
        } catch (IllegalArgumentException e) {
            refuse(response, TENANT_HEADER + " is not a valid identifier.");
            return;
        }

        TenantContext.set(tenantId);
        MDC.put("tenantId", tenantId.toString());
        try {
            chain.doFilter(request, response);
        } finally {
            TenantContext.clear();
            MDC.remove("tenantId");
        }
    }
}
