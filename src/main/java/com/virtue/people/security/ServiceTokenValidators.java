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

/**
 * What makes a token a service token for this service, and what makes one a staff
 * session. The two are never interchangeable.
 */
public final class ServiceTokenValidators {

    /** This service's id: the {@code aud} every service token for it carries. */
    public static final String AUDIENCE = "people";

    private static final String TOKEN_USE = "token_use";

    private ServiceTokenValidators() {
    }

    /** Steps 2-4: typ, issuer, token_use, audience, expiry with 30 s of skew. */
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

    /**
     * Spring's defaults, no {@code token_use} - a session never carries one - and
     * a {@code staff} claim: a client session is refused here as unauthenticated,
     * so no staff route can ever serve one (013 R-902).
     */
    public static OAuth2TokenValidator<Jwt> session() {
        return new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefault(),
                jwt -> jwt.hasClaim(TOKEN_USE) || !uuid(jwt.getClaimAsString(TokenClaims.STAFF))
                        ? OAuth2TokenValidatorResult.failure(
                                new OAuth2Error("invalid_token", "Not a staff session", null))
                        : OAuth2TokenValidatorResult.success());
    }

    /**
     * A client session (013 R-903): a {@code client} claim, and neither
     * {@code staff}, {@code perms} nor {@code token_use}. A token carrying both
     * profiles is refused rather than read as either.
     */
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
