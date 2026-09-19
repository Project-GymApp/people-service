package com.virtue.people.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.virtue.people.support.IntegrationTestBase;
import com.virtue.people.support.TestTokens;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.web.server.LocalServerPort;

/**
 * The operator surface is a different door, not a more privileged version of the
 * staff one (spec FR-051, SC-009).
 *
 * <p>Separate ports rather than a path prefix, so one misconfigured route cannot
 * put the creation of a gym's first employee on the internet — and so "not
 * publicly exposed" is something infrastructure enforces rather than something
 * configuration promises.
 */
class OperatorPortIsolationTest extends IntegrationTestBase {

    private final HttpClient http = HttpClient.newHttpClient();

    @LocalServerPort
    private int applicationPort;

    @Test
    @DisplayName("the operator path is unroutable on the application port")
    void operatorPathIsDeniedOnTheApplicationPort() throws Exception {
        String token = TestTokens.forStaff(UUID.randomUUID(), UUID.randomUUID(), "staff.create");

        HttpResponse<String> response = send(HttpRequest
                .newBuilder(URI.create("http://localhost:" + applicationPort
                        + "/operator/v1/tenants/" + UUID.randomUUID() + "/owner"))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + token)
                .header("X-Operator-Credential", OPERATOR_CREDENTIAL)
                .POST(HttpRequest.BodyPublishers.ofString("{}")));

        // Denied outright, even carrying both credentials: the route does not
        // exist on this port.
        assertThat(response.statusCode()).isIn(401, 403, 404);
    }

    @Test
    @DisplayName("the operator credential grants nothing on the tenant-facing API")
    void operatorCredentialIsWorthlessOnTheApplicationPort() throws Exception {
        HttpResponse<String> response = send(HttpRequest
                .newBuilder(URI.create("http://localhost:" + applicationPort
                        + "/api/v1/clients"))
                .header("X-Operator-Credential", OPERATOR_CREDENTIAL)
                .GET());

        assertThat(response.statusCode())
                .as("an operator credential is not a staff session")
                .isNotEqualTo(200);
    }

    @Test
    @DisplayName("a staff session token is worthless on the operator port")
    void staffTokenIsWorthlessOnTheOperatorPort() throws Exception {
        String token = TestTokens.forStaff(UUID.randomUUID(), UUID.randomUUID(),
                "staff.create", "users.update");

        HttpResponse<String> response = send(HttpRequest
                .newBuilder(URI.create("http://localhost:" + OPERATOR_PORT
                        + "/operator/v1/tenants/" + UUID.randomUUID() + "/owner"))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + token)
                .POST(HttpRequest.BodyPublishers.ofString("{}")));

        assertThat(response.statusCode()).isEqualTo(401);
    }

    @Test
    @DisplayName("the internal contracts are not served on the operator port")
    void internalContractsAreNotOnTheOperatorPort() throws Exception {
        HttpResponse<String> response = send(HttpRequest
                .newBuilder(URI.create("http://localhost:" + OPERATOR_PORT
                        + "/internal/v1/staff/" + UUID.randomUUID() + "/active"))
                .header("X-Operator-Credential", OPERATOR_CREDENTIAL)
                .GET());

        // The operator credential authenticates provisioning, not reads of
        // people. Each surface answers for itself.
        assertThat(response.statusCode()).isNotEqualTo(200);
    }

    private HttpResponse<String> send(HttpRequest.Builder request) throws Exception {
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
}
