package com.virtue.people.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Establishes the tenant from the verified token, and from nowhere else: a path,
 * query or body value is caller-controlled and forgeable.
 *
 * <p>A missing or malformed claim leaves the context unset, so downstream work
 * reads nothing rather than guessing which tenant was meant.
 */
@Component
public class TenantAuthenticationFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
            FilterChain chain) throws ServletException, IOException {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication instanceof JwtAuthenticationToken jwtAuthentication) {
            establishTenant(jwtAuthentication.getToken());
        }
        chain.doFilter(request, response);
    }

    private void establishTenant(Jwt token) {
        String claim = token.getClaimAsString(TokenClaims.TENANT);
        if (claim == null || claim.isBlank()) {
            return;
        }
        try {
            UUID tenantId = UUID.fromString(claim);
            TenantContext.set(tenantId);
            MDC.put("tenantId", tenantId.toString());
        } catch (IllegalArgumentException e) {
            TenantContext.clear();
        }
    }
}
