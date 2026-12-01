package com.virtue.people.support;

import com.nimbusds.jose.crypto.RSASSAVerifier;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * A stand-in for the Organization Service's C5 contract.
 *
 * <p>A real HTTP server on a random port rather than a mocked bean: replacing
 * the client with a mock would create a second Spring context, and the operator
 * port can only be bound once — but more importantly it would stop testing the
 * thing that actually breaks, which is what this service does when the network
 * answer is slow, absent or unexpected.
 *
 * <p>Tests drive it with {@link #active}, {@link #inactive}, {@link #unknown}
 * and {@link #stop()}; {@code stop()} is how "Organization is down" is
 * expressed, and nothing else about the gym should care.
 */
public final class FakeOrganization {

    private static final Map<UUID, String> BRANCHES = new ConcurrentHashMap<>();

    private static HttpServer server;
    private static int port;

    private FakeOrganization() {
    }

    static synchronized int start() {
        if (server != null) {
            return port;
        }
        try {
            server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            server.createContext("/internal/v1/branches/", FakeOrganization::handle);
            server.start();
            port = server.getAddress().getPort();
            return port;
        } catch (IOException e) {
            throw new IllegalStateException("Could not start the Organization stand-in", e);
        }
    }

    /** A branch this gym is operating. */
    public static UUID active() {
        UUID id = UUID.randomUUID();
        BRANCHES.put(id, "ACTIVE");
        return id;
    }

    /** A branch the gym has closed. Assignments to it must be refused. */
    public static UUID inactive() {
        UUID id = UUID.randomUUID();
        BRANCHES.put(id, "INACTIVE");
        return id;
    }

    /** Never answered: not this gym's branch, or not a branch at all. */
    public static UUID unknown() {
        return UUID.randomUUID();
    }

    public static void close(UUID branchId) {
        BRANCHES.put(branchId, "INACTIVE");
    }

    /** Organization becomes unreachable, as it would during its own deploy. */
    public static synchronized void stop() {
        if (server != null) {
            server.stop(0);
            server = null;
        }
    }

    public static synchronized void restart() {
        if (server == null) {
            try {
                server = HttpServer.create(new InetSocketAddress("localhost", port), 0);
                server.createContext("/internal/v1/branches/", FakeOrganization::handle);
                server.start();
            } catch (IOException e) {
                throw new IllegalStateException("Could not restart the Organization stand-in", e);
            }
        }
    }

    private static boolean isStaffSession(String authorization) {
        if (authorization == null || !authorization.startsWith("Bearer ")) {
            return false;
        }
        try {
            SignedJWT jwt = SignedJWT.parse(authorization.substring("Bearer ".length()));
            JWTClaimsSet claims = jwt.getJWTClaimsSet();
            return jwt.verify(new RSASSAVerifier(TestTokens.publicKey()))
                    && claims.getClaim("tenant") != null
                    && claims.getClaim("token_use") == null
                    && claims.getExpirationTime().after(new Date());
        } catch (Exception e) {
            return false;
        }
    }

    private static void handle(HttpExchange exchange) throws IOException {
        // C5 takes the caller's forwarded staff session and nothing else (001
        // C21), as the real Organization does.
        if (!isStaffSession(exchange.getRequestHeaders().getFirst("Authorization"))) {
            exchange.sendResponseHeaders(401, -1);
            exchange.close();
            return;
        }
        String path = exchange.getRequestURI().getPath();
        String id = path.substring(path.lastIndexOf('/') + 1);

        String status = null;
        try {
            status = BRANCHES.get(UUID.fromString(id));
        } catch (IllegalArgumentException ignored) {
            // A malformed id is simply not a branch.
        }

        byte[] body;
        int code;
        if (status == null) {
            code = 404;
            body = "{}".getBytes(StandardCharsets.UTF_8);
        } else {
            code = 200;
            body = ("{\"branchId\":\"" + id + "\",\"name\":\"Sede Norte\",\"status\":\""
                    + status + "\",\"city\":\"Bogota\"}").getBytes(StandardCharsets.UTF_8);
        }

        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(code, body.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(body);
        }
    }
}
