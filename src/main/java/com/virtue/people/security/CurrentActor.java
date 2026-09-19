package com.virtue.people.security;

import java.util.Optional;
import java.util.UUID;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/**
 * Who is performing the operation, for the activity trail.
 *
 * <p>Every relevant administrative action must be attributable to a tenant and
 * an actor (Constitution VII), and the actor is the employee named by the
 * verified token — never a value the caller supplies in a body, which would make
 * the audit trail forgeable by the person it is meant to hold to account.
 *
 * <p>Empty for operator work, which has no staff actor: the gym's first employee
 * is what provisioning is creating. Those events are attributed to the system
 * instead (spec FR-058).
 */
public final class CurrentActor {

    private CurrentActor() {
    }

    public static Optional<UUID> staffId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (!(authentication instanceof JwtAuthenticationToken jwt)) {
            return Optional.empty();
        }
        String claim = jwt.getToken().getClaimAsString(TokenClaims.STAFF);
        if (claim == null || claim.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(UUID.fromString(claim));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }
}
