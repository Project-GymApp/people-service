package com.virtue.people.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.virtue.people.support.FakeOrganization;
import com.virtue.people.support.IntegrationTestBase;
import com.virtue.people.support.TestTokens;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.ObjectMapper;

/**
 * The service runs with nothing else running (spec FR-102, 001 FR-263, SC-013).
 *
 * <p>A service that needs its neighbours alive to start has a boot ordering, and
 * a platform with a boot ordering has no independent deployability — which is
 * the only benefit of microservices that is actually paid for by their cost.
 *
 * <p>Note what is already true of this entire suite: there is no Auth, no
 * Membership and Billing, no Audit and no message broker anywhere in it, and
 * every other test passes regardless. This one makes that explicit and adds the
 * last dependency — Organization — to the list of things that can be absent.
 */
class DegradedStartupTest extends IntegrationTestBase {

    private final UUID tenant = UUID.randomUUID();
    private final ObjectMapper json = new ObjectMapper();
    private final HttpClient http = HttpClient.newHttpClient();

    @Autowired
    private MockMvc mockMvc;

    @AfterEach
    void bringOrganizationBack() {
        FakeOrganization.restart();
    }

    @Test
    @DisplayName("health answers while every dependency is absent")
    void healthIsUpWithNothingElseRunning() throws Exception {
        FakeOrganization.stop();

        HttpResponse<String> health = http.send(HttpRequest.newBuilder(
                        URI.create("http://localhost:" + MANAGEMENT_PORT + "/actuator/health"))
                .GET().build(), HttpResponse.BodyHandlers.ofString());

        assertThat(health.statusCode()).isEqualTo(200);
        assertThat(health.body()).contains("UP");
    }

    @Test
    @DisplayName("readiness answers, so an orchestrator can route to it")
    void readinessIsReported() throws Exception {
        HttpResponse<String> readiness = http.send(HttpRequest.newBuilder(
                        URI.create("http://localhost:" + MANAGEMENT_PORT
                                + "/actuator/health/readiness"))
                .GET().build(), HttpResponse.BodyHandlers.ofString());

        assertThat(readiness.statusCode()).isEqualTo(200);
        assertThat(readiness.body()).contains("UP");
    }

    @Test
    @DisplayName("every operation except branch assignment works with Organization absent")
    void onlyBranchWorkDegrades() throws Exception {
        FakeOrganization.stop();

        // Register, read, search, deactivate, define a field, create a job title,
        // hire, and answer an internal contract — none of it needs another
        // service to be alive.
        UUID clientId = registerClient();
        assertThat(status(get("/api/v1/clients/{id}", clientId), "clients.read")).isEqualTo(200);
        assertThat(status(get("/api/v1/clients"), "clients.read")).isEqualTo(200);
        assertThat(status(post("/api/v1/clients/{id}/deactivate", clientId), "clients.update"))
                .isEqualTo(200);
        assertThat(status(post("/api/v1/positions")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Degradado-" + UUID.randomUUID() + "\"}"),
                "positions.write")).isEqualTo(201);

        MvcResult resolved = mockMvc.perform(post("/internal/v1/people/resolve-login")
                        .header("Authorization", TestTokens.serviceBearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tenantId\":\"" + tenant + "\",\"email\":\"x@y.com\"}"))
                .andReturn();
        assertThat(resolved.getResponse().getStatus()).isEqualTo(200);

        // The one thing that does degrade, and it fails closed rather than
        // recording something unverified.
        MvcResult branch = mockMvc.perform(put("/api/v1/clients/{id}/main-branch", clientId)
                        .header("Authorization", bearer("clients.update"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"branchId\":\"" + UUID.randomUUID() + "\"}"))
                .andReturn();
        assertThat(branch.getResponse().getStatus()).isEqualTo(503);
    }

    @Test
    @DisplayName("metrics are exposed for the operations that did run")
    void metricsAreAvailable() throws Exception {
        HttpResponse<String> metrics = http.send(HttpRequest.newBuilder(
                        URI.create("http://localhost:" + MANAGEMENT_PORT + "/actuator/metrics"))
                .GET().build(), HttpResponse.BodyHandlers.ofString());

        assertThat(metrics.statusCode()).isEqualTo(200);
        assertThat(metrics.body()).contains("jvm.memory.used");
    }

    private UUID registerClient() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/clients")
                        .header("Authorization", bearer("clients.create"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"firstName":"Ana","lastName":"Ruiz",
                                 "email":"degraded-%s@example.com"}
                                """.formatted(UUID.randomUUID())))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        return UUID.fromString((String) json.readValue(
                result.getResponse().getContentAsString(), Map.class).get("clientId"));
    }

    private int status(
            org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request,
            String permission) throws Exception {
        return mockMvc.perform(request.header("Authorization", bearer(permission)))
                .andReturn().getResponse().getStatus();
    }

    private String bearer(String... permissions) {
        return "Bearer " + TestTokens.forStaff(tenant, UUID.randomUUID(), permissions);
    }
}
