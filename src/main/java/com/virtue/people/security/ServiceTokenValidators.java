package com.virtue.people.security;

import java.time.Duration;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtAudienceValidator;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.JwtTypeValidator;
import org.springframework.security.oauth2.jwt.JwtValidators;

public final class ServiceTokenValidators {

    public static final String AUDIENCE = "people";

    private static final String TOKEN_USE = "token_use";

    private ServiceTokenValidators() {
    }

    public static OAuth2TokenValidator<Jwt> serviceToken(String issuer) {
        JwtTypeValidator type = new JwtTypeValidator("svc+jwt");
        type.setAllowEmpty(false);
        return new DelegatingOAuth2TokenValidator<>(
                type,
                new JwtTimestampValidator(Duration.ofSeconds(30)),
                new JwtIssuerValidator(issuer),
                new JwtClaimValidator<String>(TOKEN_USE, "service"::equals),
                new JwtAudienceValidator(AUDIENCE));
    }

    public static OAuth2TokenValidator<Jwt> session() {
        return new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefault(),
                jwt -> jwt.hasClaim(TOKEN_USE) || !uuid(jwt.getClaimAsString(TokenClaims.STAFF))
                        ? OAuth2TokenValidatorResult.failure(
                                new OAuth2Error("invalid_token", "Not a staff session", null))
                        : OAuth2TokenValidatorResult.success());
    }

    public static OAuth2TokenValidator<Jwt> clientSession() {
        return new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefault(),
                jwt -> jwt.hasClaim(TOKEN_USE) || jwt.hasClaim(TokenClaims.STAFF)
                                || jwt.hasClaim(TokenClaims.PERMISSIONS)
                                || !uuid(jwt.getClaimAsString(TokenClaims.CLIENT))
                        ? OAuth2TokenValidatorResult.failure(
                                new OAuth2Error("invalid_token", "Not a client session", null))
                        : OAuth2TokenValidatorResult.success());
    }

    private static boolean uuid(String value) {
        if (value == null) {
            return false;
        }
        try {
            java.util.UUID.fromString(value);
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
