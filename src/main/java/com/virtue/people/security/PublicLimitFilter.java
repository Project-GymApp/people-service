package com.virtue.people.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.OptionalLong;
import org.springframework.web.filter.OncePerRequestFilter;

class PublicLimitFilter extends OncePerRequestFilter {

    private final SourceAddress address;
    private final SourceLimit limit;

    PublicLimitFilter(SourceAddress address, int requestsPerHour) {
        this.address = address;
        this.limit = new SourceLimit(requestsPerHour, System::currentTimeMillis);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
            FilterChain chain) throws ServletException, IOException {
        response.setHeader("Cache-Control", "no-store");
        OptionalLong wait = limit.retryAfterSeconds(address.of(request));
        if (wait.isEmpty()) {
            chain.doFilter(request, response);
            return;
        }
        response.setStatus(429);
        response.setHeader("Retry-After", String.valueOf(wait.getAsLong()));
        response.setContentType("application/problem+json");
        response.getWriter().write("{\"type\":\"https://virtue.app/errors/rate-limited\","
                + "\"title\":\"Too many requests\",\"status\":429,\"detail\":\"Try again later.\"}");
    }
}
