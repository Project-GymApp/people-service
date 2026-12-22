package com.virtue.people.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "virtue.security.jwt")
public record JwtProperties(String publicKey, String jwksUri, String issuer) {
}
