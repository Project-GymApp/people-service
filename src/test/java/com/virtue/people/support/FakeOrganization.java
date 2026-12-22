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

    public static UUID active() {
        UUID id = UUID.randomUUID();
        BRANCHES.put(id, "ACTIVE");
        return id;
    }

    public static UUID inactive() {
        UUID id = UUID.randomUUID();
        BRANCHES.put(id, "INACTIVE");
        return id;
    }

    public static UUID unknown() {
        return UUID.randomUUID();
    }

    public static void close(UUID branchId) {
        BRANCHES.put(branchId, "INACTIVE");
    }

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
