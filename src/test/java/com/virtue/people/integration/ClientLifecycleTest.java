package com.virtue.people.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.virtue.people.support.IntegrationTestBase;
import com.virtue.people.support.TestTokens;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.ObjectMapper;

/**
 * Registering a member, keeping their record current, and marking them gone —
 * the gym's highest-volume operation, and the one nothing else can happen
 * without.
 */
class ClientLifecycleTest extends IntegrationTestBase {

    private static final UUID TENANT = UUID.randomUUID();

    private final ObjectMapper json = new ObjectMapper();

    @Autowired
    private MockMvc mockMvc;

    @Test
    @DisplayName("a client is registered with no enrollment and no membership")
    void registersWithoutAnyCommercialRecord() throws Exception {
        Map<String, Object> client = register(body("Ana", "Ruiz", newEmail()));

        assertThat(client.get("clientId")).isNotNull();
        assertThat(client.get("userId")).isNotNull();
        assertThat(client.get("registrationDate")).isNotNull();
        // Nothing about enrollments or memberships is required, referenced or
        // created: those belong to Membership and Billing (spec FR-011).
        assertThat(client.keySet()).containsExactlyInAnyOrder(
                "clientId", "userId", "registrationDate");
    }

    @Test
    @DisplayName("the record reads back with everything the front desk recorded")
    void readsBackInFull() throws Exception {
        String email = newEmail();
        UUID clientId = UUID.fromString((String) register(body("Ana", "Ruiz", email))
                .get("clientId"));

        Map<String, Object> detail = read(clientId);

        assertThat(detail.get("firstName")).isEqualTo("Ana");
        assertThat(detail.get("email")).isEqualTo(email);
        assertThat(detail.get("status")).isEqualTo("ACTIVE");
        assertThat(detail.get("emergencyContactName")).isEqualTo("Bruno Ruiz");
    }

    @Test
    @DisplayName("editing a client changes what was asked and nothing else")
    void updatesOnlyWhatWasSent() throws Exception {
        String email = newEmail();
        UUID clientId = UUID.fromString((String) register(body("Ana", "Ruiz", email))
                .get("clientId"));

        MvcResult result = mockMvc.perform(patch("/api/v1/clients/{id}", clientId)
                        .header("Authorization", bearer("clients.update"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"+57 301 111 1111\",\"notes\":\"Prefers mornings\"}"))
                .andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        Map<String, Object> detail = read(clientId);
        assertThat(detail.get("phone")).isEqualTo("+57 301 111 1111");
        assertThat(detail.get("notes")).isEqualTo("Prefers mornings");
        assertThat(detail.get("email")).as("untouched fields stay as they were").isEqualTo(email);
        assertThat(detail.get("firstName")).isEqualTo("Ana");
    }

    @Test
    @DisplayName("a client who leaves keeps every detail, and can come back")
    void deactivationDestroysNothing() throws Exception {
        String email = newEmail();
        UUID clientId = UUID.fromString((String) register(body("Ana", "Ruiz", email))
                .get("clientId"));

        mockMvc.perform(post("/api/v1/clients/{id}/deactivate", clientId)
                .header("Authorization", bearer("clients.update"))).andReturn();

        Map<String, Object> inactive = read(clientId);
        assertThat(inactive.get("status")).isEqualTo("INACTIVE");
        // Still fully readable: the gym's history of a member is the point.
        assertThat(inactive.get("email")).isEqualTo(email);
        assertThat(inactive.get("emergencyContactName")).isEqualTo("Bruno Ruiz");

        mockMvc.perform(post("/api/v1/clients/{id}/activate", clientId)
                .header("Authorization", bearer("clients.update"))).andReturn();

        Map<String, Object> reactivated = read(clientId);
        assertThat(reactivated.get("status")).isEqualTo("ACTIVE");
        assertThat(reactivated.get("clientId")).as("the same record, not a second one")
                .isEqualTo(clientId.toString());
    }

    @Test
    @DisplayName("no delete exists on this surface")
    void noDeleteEndpointExists() throws Exception {
        UUID clientId = UUID.fromString((String) register(body("Ana", "Ruiz", newEmail()))
                .get("clientId"));

        MvcResult result = mockMvc.perform(
                        org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                                .delete("/api/v1/clients/{id}", clientId)
                                .header("Authorization", bearer("clients.update")))
                .andReturn();

        assertThat(result.getResponse().getStatus()).isIn(404, 405);
    }

    private Map<String, Object> register(String body) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/clients")
                        .header("Authorization", bearer("clients.create"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        return json.readValue(result.getResponse().getContentAsString(), Map.class);
    }

    private Map<String, Object> read(UUID clientId) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/v1/clients/{id}", clientId)
                        .header("Authorization", bearer("clients.read")))
                .andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        return json.readValue(result.getResponse().getContentAsString(), Map.class);
    }

    private String body(String firstName, String lastName, String email) {
        return """
                {"documentType":"CC","documentNumber":"%s","firstName":"%s","lastName":"%s",
                 "email":"%s","phone":"+57 300 000 0000",
                 "emergencyContactName":"Bruno Ruiz","emergencyContactPhone":"+57 300 111 1111"}
                """.formatted("DOC-" + UUID.randomUUID(), firstName, lastName, email);
    }

    private String newEmail() {
        return "client-" + UUID.randomUUID() + "@example.com";
    }

    private String bearer(String... permissions) {
        return "Bearer " + TestTokens.forStaff(TENANT, UUID.randomUUID(), permissions);
    }
}
