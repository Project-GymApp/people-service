package com.virtue.people.security;

import java.util.Optional;
import java.util.UUID;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

public final class CurrentActor {

    private CurrentActor() {
    }

    public static Optional<UUID> staffId() {
        return claim(TokenClaims.STAFF);
    }

    public static Optional<UUID> clientId() {
        return claim(TokenClaims.CLIENT);
    }

    private static Optional<UUID> claim(String name) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (!(authentication instanceof JwtAuthenticationToken jwt)) {
            return Optional.empty();
        }
        String claim = jwt.getToken().getClaimAsString(name);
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
