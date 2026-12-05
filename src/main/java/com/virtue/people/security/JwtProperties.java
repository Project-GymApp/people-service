package com.virtue.people.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param publicKey a fixed verification key, for tests; {@code jwksUri} takes
 *     precedence when set
 */
@ConfigurationProperties(prefix = "virtue.security.jwt")
public record JwtProperties(String publicKey, String jwksUri, String issuer) {
}
