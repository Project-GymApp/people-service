package com.virtue.people.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param publicKey used until Auth exists; {@code jwksUri} takes precedence once
 *     set, which is the whole of the change needed when Auth ships
 */
@ConfigurationProperties(prefix = "virtue.security.jwt")
public record JwtProperties(String publicKey, String jwksUri, String issuer) {
}
