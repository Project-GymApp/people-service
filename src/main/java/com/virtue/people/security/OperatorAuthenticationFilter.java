package com.virtue.people.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Authenticates the operator surface with a single static credential; there is
 * deliberately no operator account model.
 *
 * <p>A staff session token is refused outright, whatever permissions it carries.
 */
public class OperatorAuthenticationFilter extends OncePerRequestFilter {

    private static final String OPERATOR_HEADER = "X-Operator-Credential";

    private final byte[] expected;

    public OperatorAuthenticationFilter(String credential) {
        this.expected = credential == null ? new byte[0] : credential.getBytes(StandardCharsets.UTF_8);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
            FilterChain chain) throws ServletException, IOException {
        if (carriesStaffToken(request) || !presentsOperatorCredential(request)) {
            // setStatus, not sendError: an error dispatch re-enters the security
            // chain and is denied there as 403, hiding the real reason.
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            return;
        }
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("operator", null,
                        List.of(new SimpleGrantedAuthority("ROLE_OPERATOR"))));
        try {
            chain.doFilter(request, response);
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private boolean carriesStaffToken(HttpServletRequest request) {
        return request.getHeader("Authorization") != null;
    }

    /** Constant-time: a timing difference leaks the credential a character at a time. */
    private boolean presentsOperatorCredential(HttpServletRequest request) {
        String presented = request.getHeader(OPERATOR_HEADER);
        return presented != null && expected.length > 0
                && MessageDigest.isEqual(expected, presented.getBytes(StandardCharsets.UTF_8));
    }
}
