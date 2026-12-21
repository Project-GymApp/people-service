package com.virtue.people.support;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.UUID;

/**
 * Mints signed access tokens for tests.
 *
 * <p>Auth issues the real ones. Tests need no running Auth: this service only
 * ever <em>verifies</em> tokens, and verification needs a public key and the
 * claim names, neither of which requires Auth to be running.
 *
 * <p>Building a stand-in issuer inside the service was deliberately avoided — it
 * would be a second, divergent implementation of the one thing that has to be
 * identical everywhere.
 */
public final class TestTokens {

    private static final KeyPair KEY_PAIR = generateKeyPair();

    private TestTokens() {
    }

    /** The public key, PEM-less base64, for {@code virtue.security.jwt.public-key}. */
    public static String publicKeyBase64() {
        return Base64.getEncoder().encodeToString(KEY_PAIR.getPublic().getEncoded());
    }

    public static String forStaff(UUID tenantId, UUID staffId, String... permissions) {
        return sign(tenantId, staffId, List.of(permissions));
    }

    /** A token with a tenant but no permissions, for asserting 403 rather than 401. */
    public static String withoutPermissions(UUID tenantId) {
        return sign(tenantId, UUID.randomUUID(), List.of());
    }

    /** Every scope this service's internal endpoints require. */
    public static final String[] ALL_SCOPES = {"people:resolve-login", "people:staff-active",
            "people:person-summary", "people:person-summaries", "people:clients-list",
            "people:client-email-read", "people:client-email-set"};

    /** A service token for this service carrying every scope, as {@code Bearer ...}. */
    public static String serviceBearer() {
        return "Bearer " + forService("people", 300, ALL_SCOPES);
    }

    /**
     * A service token as Auth issues it: typ {@code svc+jwt}, no tenant.
     *
     * @param secondsToLive negative for one that has already expired
     */
    public static String forService(String audience, long secondsToLive, String... scopes) {
        return forCaller("auth", audience, secondsToLive, scopes);
    }

    /** The same, naming the calling service as Auth does in {@code sub}. */
    public static String forCaller(String caller, String audience, long secondsToLive, String... scopes) {
        try {
            Instant now = Instant.now();
            JWTClaimsSet claims = new JWTClaimsSet.Builder()
                    .issuer("virtue-auth")
                    .subject(caller)
                    .audience(audience)
                    .claim("scope", String.join(" ", scopes))
                    .claim("token_use", "service")
                    .jwtID(UUID.randomUUID().toString())
                    .issueTime(Date.from(now.minusSeconds(Math.max(0, -secondsToLive) + 300)))
                    .expirationTime(Date.from(now.plusSeconds(secondsToLive)))
                    .build();
            SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256)
                    .type(new JOSEObjectType("svc+jwt")).build(), claims);
            jwt.sign(new RSASSASigner((RSAPrivateKey) KEY_PAIR.getPrivate()));
            return jwt.serialize();
        } catch (Exception e) {
            throw new IllegalStateException("Could not mint a test service token", e);
        }
    }

    /** A client session (013): {@code client}, and no {@code staff} or {@code perms}. */
    public static String forClient(UUID tenantId, UUID clientId) {
        try {
            Instant now = Instant.now();
            JWTClaimsSet claims = new JWTClaimsSet.Builder()
                    .issuer("virtue-auth")
                    .subject(UUID.randomUUID().toString())
                    .claim("tenant", tenantId.toString())
                    .claim("client", clientId.toString())
                    .jwtID(UUID.randomUUID().toString())
                    .issueTime(Date.from(now))
                    .expirationTime(Date.from(now.plusSeconds(600)))
                    .build();
            SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256), claims);
            jwt.sign(new RSASSASigner((RSAPrivateKey) KEY_PAIR.getPrivate()));
            return jwt.serialize();
        } catch (Exception e) {
            throw new IllegalStateException("Could not mint a test client token", e);
        }
    }

    /** An operator's token (015), as the console gets it from Auth. No route of this service takes one. */
    public static String forOperator(UUID operatorId) {
        try {
            Instant now = Instant.now();
            JWTClaimsSet claims = new JWTClaimsSet.Builder()
                    .issuer("virtue-auth")
                    .audience("virtue-console")
                    .subject(operatorId.toString())
                    .claim("sid", UUID.randomUUID().toString())
                    .claim("token_use", "operator")
                    .jwtID(UUID.randomUUID().toString())
                    .issueTime(Date.from(now))
                    .expirationTime(Date.from(now.plusSeconds(45)))
                    .build();
            SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256)
                    .type(new JOSEObjectType("op+jwt")).build(), claims);
            jwt.sign(new RSASSASigner((RSAPrivateKey) KEY_PAIR.getPrivate()));
            return jwt.serialize();
        } catch (Exception e) {
            throw new IllegalStateException("Could not mint a test operator token", e);
        }
    }

    private static String sign(UUID tenantId, UUID staffId, List<String> permissions) {
        try {
            Instant now = Instant.now();
            JWTClaimsSet claims = new JWTClaimsSet.Builder()
                    .issuer("virtue-auth")
                    .subject(UUID.randomUUID().toString())
                    .claim("tenant", tenantId == null ? null : tenantId.toString())
                    .claim("staff", staffId.toString())
                    .claim("perms", permissions)
                    .jwtID(UUID.randomUUID().toString())
                    .issueTime(Date.from(now))
                    // Ten minutes, the platform's single bound for permission
                    // staleness, suspension and deactivation.
                    .expirationTime(Date.from(now.plusSeconds(600)))
                    .build();
            SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256), claims);
            jwt.sign(new RSASSASigner((RSAPrivateKey) KEY_PAIR.getPrivate()));
            return jwt.serialize();
        } catch (Exception e) {
            throw new IllegalStateException("Could not mint a test token", e);
        }
    }

    private static KeyPair generateKeyPair() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return generator.generateKeyPair();
        } catch (Exception e) {
            throw new IllegalStateException("Could not generate a test key pair", e);
        }
    }

    public static RSAPublicKey publicKey() {
        return (RSAPublicKey) KEY_PAIR.getPublic();
    }
}
