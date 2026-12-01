package com.virtue.people.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.virtue.people.support.FakeOrganization;
import com.virtue.people.support.IntegrationTestBase;
import com.virtue.people.support.TestTokens;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.web.server.LocalServerPort;
import tools.jackson.databind.ObjectMapper;

/**
 * The tenant-facing surface over real HTTP, through the actual servlet
 * container.
 *
 * <p>Every other test here drives MockMvc, which is faster and enough for
 * business behaviour — but it is not a servlet container. It does not do error
 * dispatch, and that difference hid a real defect: a missing tenant header
 * answered 401 instead of 400, because {@code sendError} re-entered the security
 * chain. MockMvc reported 400 the whole time.
 *
 * <p>So this walks the front desk's actual day over the wire — register, read,
 * search, correct, assign a branch, deactivate — and checks the status codes a
 * caller really receives, not the ones a test harness synthesises.
 */
class RealHttpSmokeTest extends IntegrationTestBase {

    private final UUID tenant = UUID.randomUUID();
    private final ObjectMapper json = new ObjectMapper();
    private final HttpClient http = HttpClient.newHttpClient();

    @LocalServerPort
    private int port;

    @Test
    @DisplayName("a receptionist's whole day works over real HTTP")
    void theFrontDeskDayWorks() throws Exception {
        UUID branch = FakeOrganization.active();
        String email = "smoke-" + UUID.randomUUID() + "@example.com";

        HttpResponse<String> registered = send("POST", "/api/v1/clients", """
                {"documentType":"CC","documentNumber":"%s","firstName":"Ana","lastName":"Ruiz",
                 "email":"%s","phone":"+57 300 000 0000","mainBranchId":"%s"}
                """.formatted("DOC-" + UUID.randomUUID(), email, branch),
                "clients.create");
        assertThat(registered.statusCode()).isEqualTo(201);

        Map<String, Object> created = json.readValue(registered.body(), Map.class);
        String clientId = (String) created.get("clientId");
        String userId = (String) created.get("userId");

        assertThat(send("GET", "/api/v1/clients/" + clientId, null, "clients.read").statusCode())
                .isEqualTo(200);
        assertThat(send("GET", "/api/v1/clients?q=Ana", null, "clients.read").statusCode())
                .isEqualTo(200);
        assertThat(send("PATCH", "/api/v1/clients/" + clientId,
                "{\"phone\":\"+57 301 222 3333\"}", "clients.update").statusCode())
                .isEqualTo(200);
        assertThat(send("PUT", "/api/v1/clients/" + clientId + "/main-branch",
                "{\"branchId\":\"" + FakeOrganization.active() + "\"}", "clients.update")
                .statusCode()).isEqualTo(200);
        assertThat(send("GET", "/api/v1/people/" + userId, null, "users.read").statusCode())
                .isEqualTo(200);
        assertThat(send("POST", "/api/v1/clients/" + clientId + "/deactivate", null,
                "clients.update").statusCode()).isEqualTo(200);
    }

    @Test
    @DisplayName("refusals carry the status a caller can act on, not the container's default")
    void refusalsAreWhatTheContractSays() throws Exception {
        String email = "smoke-refusal-" + UUID.randomUUID() + "@example.com";
        String body = """
                {"firstName":"Ana","lastName":"Ruiz","email":"%s"}
                """.formatted(email);

        assertThat(send("POST", "/api/v1/clients", body, "clients.create").statusCode())
                .isEqualTo(201);

        // Each of these is a different refusal, and each must survive the
        // container's error handling intact.
        assertThat(send("POST", "/api/v1/clients", body, "clients.create").statusCode())
                .as("already registered in this gym")
                .isEqualTo(409);
        assertThat(send("GET", "/api/v1/clients/" + UUID.randomUUID(), null, "clients.read")
                .statusCode()).as("unknown, or another gym's").isEqualTo(404);
        assertThat(send("POST", "/api/v1/clients", "{\"lastName\":\"Ruiz\"}", "clients.create")
                .statusCode()).as("a required field is missing").isEqualTo(400);
        assertThat(send("POST", "/api/v1/clients", "not json at all", "clients.create")
                .statusCode()).as("an unreadable body").isEqualTo(400);
        assertThat(send("GET", "/api/v1/clients?limit=5000", null, "clients.read").statusCode())
                .as("a page size above the maximum").isEqualTo(400);
        assertThat(send("DELETE", "/api/v1/clients/" + UUID.randomUUID(), null, "clients.update")
                .statusCode()).as("nothing here is ever deleted").isIn(404, 405);
        assertThat(send("GET", "/api/v1/clients", null, "some.other.permission").statusCode())
                .as("the wrong permission").isEqualTo(403);
        assertThat(sendWithoutToken("GET", "/api/v1/clients").statusCode())
                .as("no token at all").isEqualTo(401);
    }

    @Test
    @DisplayName("the internal contracts answer over real HTTP as the contract states")
    void internalContractsOverTheWire() throws Exception {
        HttpResponse<String> missingHeader = http.send(HttpRequest
                .newBuilder(URI.create(base() + "/internal/v1/staff/" + UUID.randomUUID()
                        + "/active"))
                .header("Authorization", TestTokens.serviceBearer())
                .GET().build(), HttpResponse.BodyHandlers.ofString());

        // The defect this whole test class exists for.
        assertThat(missingHeader.statusCode()).isEqualTo(400);
        assertThat(missingHeader.body()).contains("X-Virtue-Tenant-Id");

        HttpResponse<String> wrongTenant = http.send(HttpRequest
                .newBuilder(URI.create(base() + "/internal/v1/staff/" + UUID.randomUUID()
                        + "/active"))
                .header("Authorization", TestTokens.serviceBearer())
                .header("X-Virtue-Tenant-Id", UUID.randomUUID().toString())
                .GET().build(), HttpResponse.BodyHandlers.ofString());
        assertThat(wrongTenant.statusCode()).isEqualTo(404);

        HttpResponse<String> resolve = http.send(HttpRequest
                .newBuilder(URI.create(base() + "/internal/v1/people/resolve-login"))
                .header("Authorization", TestTokens.serviceBearer())
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(
                        "{\"tenantId\":\"" + tenant + "\",\"email\":\"nobody@example.com\"}"))
                .build(), HttpResponse.BodyHandlers.ofString());
        assertThat(resolve.statusCode()).isEqualTo(200);
        assertThat(resolve.body()).contains("\"found\":false");
    }

    private HttpResponse<String> send(String method, String path, String body, String permission)
            throws Exception {
        HttpRequest.BodyPublisher content = body == null
                ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(body);

        return http.send(HttpRequest.newBuilder(URI.create(base() + path))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer "
                        + TestTokens.forStaff(tenant, UUID.randomUUID(), permission))
                .method(method, content)
                .build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> sendWithoutToken(String method, String path) throws Exception {
        return http.send(HttpRequest.newBuilder(URI.create(base() + path))
                .method(method, HttpRequest.BodyPublishers.noBody())
                .build(), HttpResponse.BodyHandlers.ofString());
    }

    private String base() {
        return "http://localhost:" + port;
    }
}
