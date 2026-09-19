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

/**
 * Establishes the tenant for service-to-service calls, which arrive with no
 * session of their own.
 *
 * <p>Auth resolves a login identifier before any session exists, and
 * Organization confirms an employee during provisioning, where no staff session
 * for that tenant can exist at all. Neither can forward a token, so the tenant
 * travels explicitly: in the body for {@code resolve-login}, and in
 * {@code X-Virtue-Tenant-Id} for every other internal call (research R-006).
 *
 * <p>The header is <strong>required</strong>. Answering by identifier alone
 * would mean answering across tenants, and a default would be that same unscoped
 * read with extra steps. A caller that omits it is refused.
 *
 * <p>This fixes a defect in the inherited contract set: 001 shows these calls
 * with no tenant at all, while its own text says they return "not found or not
 * in this tenant".
 */
@Component
public class InternalTenantFilter extends OncePerRequestFilter {

    public static final String TENANT_HEADER = "X-Virtue-Tenant-Id";

    /** Names its tenant in the body, which only the controller can read. */
    private static final String RESOLVE_LOGIN = "/internal/v1/people/resolve-login";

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
            response.sendError(HttpServletResponse.SC_BAD_REQUEST,
                    TENANT_HEADER + " is required on internal calls");
            return;
        }

        UUID tenantId;
        try {
            tenantId = UUID.fromString(header);
        } catch (IllegalArgumentException e) {
            response.sendError(HttpServletResponse.SC_BAD_REQUEST,
                    TENANT_HEADER + " is not a valid identifier");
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
