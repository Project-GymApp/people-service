package com.virtue.people.contract;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.virtue.people.security.JwtProperties;
import com.virtue.people.security.OperatorProperties;
import com.virtue.people.security.SecurityConfig;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;

/**
 * Consumer side of Auth's C13, jointly with 004 (Constitution V; 004 T077).
 *
 * <p>Drives this service's real {@code jwtDecoder()} against a JWKS served in
 * exactly the shape Auth publishes - kty, kid, n, e, use, alg - and a token
 * shaped like 001 tokens.md. A verifier change that stops accepting Auth's
 * tokens, or starts accepting a forged one, fails here rather than in
 * production.
 */
class AuthJwksConsumerTest {

    private static final String JWKS_PATH = "/internal/v1/.well-known/jwks.json";

    private static HttpServer auth;
    private static RSAKey signer;
    private static String jwksUri;

    @BeforeAll
    static void publishJwks() throws Exception {
        signer = new RSAKeyGenerator(3072).keyID("k-1").generate();
        byte[] body = String.format(
                "{\"keys\":[{\"kty\":\"RSA\",\"kid\":\"k-1\",\"n\":\"%s\",\"e\":\"%s\","
                        + "\"use\":\"sig\",\"alg\":\"RS256\"}]}",
                signer.getModulus(), signer.getPublicExponent()).getBytes(StandardCharsets.UTF_8);
        auth = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        auth.createContext(JWKS_PATH, exchange -> {
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.getResponseHeaders().add("Cache-Control", "max-age=300");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        auth.start();
        jwksUri = "http://127.0.0.1:" + auth.getAddress().getPort() + JWKS_PATH;
    }

    @AfterAll
    static void stop() {
        auth.stop(0);
    }

    private JwtDecoder decoder() throws Exception {
        return new SecurityConfig(new JwtProperties(null, jwksUri, "virtue-auth"),
                new OperatorProperties(0, null)).jwtDecoder();
    }

    /** The claims 001 tokens.md fixes, and nothing else. */
    private static JWTClaimsSet claims(UUID tenant) {
        Instant now = Instant.now();
        return new JWTClaimsSet.Builder()
                .issuer("virtue-auth")
                .subject(UUID.randomUUID().toString())
                .claim("tenant", tenant.toString())
                .claim("staff", UUID.randomUUID().toString())
                .claim("perms", List.of("clients.read", "staff.read"))
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plusSeconds(600)))
                .jwtID(UUID.randomUUID().toString())
                .build();
    }

    private static String rs256(RSAKey key, JWTClaimsSet claims) throws Exception {
        SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256)
                .keyID("k-1").type(JOSEObjectType.JWT).build(), claims);
        jwt.sign(new RSASSASigner(key));
        return jwt.serialize();
    }

    @Test
    @DisplayName("accepts an RS256 token signed by the key Auth publishes, and reads its claims")
    void acceptsAuthsToken() throws Exception {
        UUID tenant = UUID.randomUUID();
        Jwt jwt = decoder().decode(rs256(signer, claims(tenant)));
        assertThat(jwt.getClaimAsString("tenant")).isEqualTo(tenant.toString());
        assertThat(jwt.getClaimAsStringList("perms")).containsExactly("clients.read", "staff.read");
    }

    @Test
    @DisplayName("rejects the same token re-signed with another key under the same kid")
    void rejectsAnotherKey() throws Exception {
        RSAKey impostor = new RSAKeyGenerator(3072).keyID("k-1").generate();
        String forged = rs256(impostor, claims(UUID.randomUUID()));
        JwtDecoder decoder = decoder();
        assertThatThrownBy(() -> decoder.decode(forged)).isInstanceOf(JwtException.class);
    }

    @Test
    @DisplayName("rejects HS256 keyed with Auth's public key (algorithm confusion)")
    void rejectsAlgorithmConfusion() throws Exception {
        SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.HS256).keyID("k-1").build(),
                claims(UUID.randomUUID()));
        jwt.sign(new MACSigner(signer.toPublicJWK().toJSONString().getBytes(StandardCharsets.UTF_8)));
        String forged = jwt.serialize();
        JwtDecoder decoder = decoder();
        assertThatThrownBy(() -> decoder.decode(forged)).isInstanceOf(JwtException.class);
    }
}
