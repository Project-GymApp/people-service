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

public final class TestTokens {

    private static final KeyPair KEY_PAIR = generateKeyPair();

    private TestTokens() {
    }

    public static String publicKeyBase64() {
        return Base64.getEncoder().encodeToString(KEY_PAIR.getPublic().getEncoded());
    }

    public static String privateKeyBase64() {
        return Base64.getEncoder().encodeToString(KEY_PAIR.getPrivate().getEncoded());
    }

    public static String forStaff(UUID tenantId, UUID staffId, String... permissions) {
        return sign(tenantId, staffId, List.of(permissions));
    }

    public static String withoutPermissions(UUID tenantId) {
        return sign(tenantId, UUID.randomUUID(), List.of());
    }

    public static final String[] ALL_SCOPES = {"people:resolve-login", "people:staff-active",
            "people:person-summary", "people:person-summaries", "people:clients-list",
            "people:client-email-read", "people:client-email-set",
            "people:registration-confirm"};

    public static String serviceBearer() {
        return "Bearer " + forService("people", 300, ALL_SCOPES);
    }

    public static String forService(String audience, long secondsToLive, String... scopes) {
        return forCaller("auth", audience, secondsToLive, scopes);
    }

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
