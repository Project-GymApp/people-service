package com.virtue.people.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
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
 * The trainer who trains at the gym she works in.
 *
 * <p>She is one person with two roles, not two records — which is precisely why
 * clients and employees are one service rather than two: the source model makes
 * both profiles of a single person, and per-gym uniqueness on email and document
 * spans both. Splitting them would have meant duplicating that uniqueness across
 * two datastores or abandoning the rule.
 */
class DualProfileTest extends IntegrationTestBase {

    private final UUID tenant = UUID.randomUUID();
    private final ObjectMapper json = new ObjectMapper();

    @Autowired
    private MockMvc mockMvc;

    @Test
    @DisplayName("hiring an existing client attaches a profile to the same person")
    void hiringAClientAddsAProfile() throws Exception {
        String email = newEmail();
        String document = newDocument();

        Map<String, Object> asClient = registerClient(email, document);
        Map<String, Object> asEmployee = hire(email, document);

        assertThat(asEmployee.get("userId")).isEqualTo(asClient.get("userId"));

        Map<String, Object> person = readPerson(UUID.fromString((String) asClient.get("userId")));
        assertThat(person.get("client")).isNotNull();
        assertThat(person.get("staff")).isNotNull();
    }

    @Test
    @DisplayName("registering an existing employee as a client does the same in reverse")
    void aClientProfileCanBeAddedToAnEmployee() throws Exception {
        String email = newEmail();
        String document = newDocument();

        Map<String, Object> asEmployee = hire(email, document);
        Map<String, Object> asClient = registerClient(email, document);

        assertThat(asClient.get("userId")).isEqualTo(asEmployee.get("userId"));
    }

    @Test
    @DisplayName("a person is matched by document even when the email differs")
    void matchedByDocument() throws Exception {
        String document = newDocument();
        Map<String, Object> asClient = registerClient(newEmail(), document);

        // Someone rehired under a new work address is still the same person.
        Map<String, Object> asEmployee = hire(null, document);

        assertThat(asEmployee.get("userId")).isEqualTo(asClient.get("userId"));
    }

    @Test
    @DisplayName("a second profile of the same kind is refused")
    void noSecondProfileOfTheSameKind() throws Exception {
        String email = newEmail();
        String document = newDocument();
        registerClient(email, document);

        MvcResult again = attemptRegisterClient(email, document);

        assertThat(again.getResponse().getStatus()).isEqualTo(409);
        assertThat(again.getResponse().getContentAsString()).contains("already a client");
    }

    @Test
    @DisplayName("ending one role leaves the other, and the person, untouched")
    void rolesEndIndependently() throws Exception {
        String email = newEmail();
        String document = newDocument();
        Map<String, Object> asClient = registerClient(email, document);
        Map<String, Object> asEmployee = hire(email, document);
        UUID userId = UUID.fromString((String) asClient.get("userId"));

        mockMvc.perform(post("/api/v1/staff/{id}/deactivate", asEmployee.get("staffId"))
                .header("Authorization", bearer("staff.update"))).andReturn();

        Map<String, Object> person = readPerson(userId);
        assertThat(person.get("status")).isEqualTo("ACTIVE");
        assertThat(((Map<String, Object>) person.get("staff")).get("status")).isEqualTo("INACTIVE");
        // She stops working here and carries on training here.
        assertThat(((Map<String, Object>) person.get("client")).get("status")).isEqualTo("ACTIVE");
    }

    private Map<String, Object> registerClient(String email, String document) throws Exception {
        MvcResult result = attemptRegisterClient(email, document);
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        return json.readValue(result.getResponse().getContentAsString(), Map.class);
    }

    private MvcResult attemptRegisterClient(String email, String document) throws Exception {
        return mockMvc.perform(post("/api/v1/clients")
                        .header("Authorization", bearer("clients.create"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"documentType":"CC","documentNumber":"%s","firstName":"Lucia",
                                 "lastName":"Pena","email":"%s"}
                                """.formatted(document, email)))
                .andReturn();
    }

    private Map<String, Object> hire(String email, String document) throws Exception {
        MvcResult position = mockMvc.perform(post("/api/v1/positions")
                        .header("Authorization", bearer("positions.write"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Entrenadora-" + UUID.randomUUID() + "\"}"))
                .andReturn();
        String positionId = (String) json.readValue(
                position.getResponse().getContentAsString(), Map.class).get("positionId");

        String emailField = email == null ? "" : "\"email\":\"" + email + "\",";
        MvcResult result = mockMvc.perform(post("/api/v1/staff")
                        .header("Authorization", bearer("staff.create"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"documentType":"CC","documentNumber":"%s","firstName":"Lucia",
                                 "lastName":"Pena",%s"positionId":"%s"}
                                """.formatted(document, emailField, positionId)))
                .andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        return json.readValue(result.getResponse().getContentAsString(), Map.class);
    }

    private Map<String, Object> readPerson(UUID userId) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/v1/people/{id}", userId)
                .header("Authorization", bearer("users.read"))).andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        return json.readValue(result.getResponse().getContentAsString(), Map.class);
    }

    private String newEmail() {
        return "dual-" + UUID.randomUUID() + "@example.com";
    }

    private String newDocument() {
        return "DOC-" + UUID.randomUUID();
    }

    private String bearer(String... permissions) {
        return "Bearer " + TestTokens.forStaff(tenant, UUID.randomUUID(), permissions);
    }
}
