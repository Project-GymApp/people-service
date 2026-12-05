package com.virtue.people.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.virtue.people.events.OutboxRecord;
import com.virtue.people.events.OutboxRepository;
import com.virtue.people.support.IntegrationTestBase;
import com.virtue.people.support.TestTokens;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

/**
 * A person and their profiles leave together, seen from the outside.
 *
 * <p>The database already refuses an active profile under an inactive person
 * ({@code PersonStatusInvariantTest} proves that over raw JDBC). This is the
 * other half: that the service does the cascade deliberately, publishes what it
 * did, and does <em>not</em> undo it on the way back.
 *
 * <p>The asymmetry is the point. Deactivating is one decision — this person has
 * left — so it takes both roles with it. Reactivating is two: someone returning
 * as a member must not silently regain employment, and with it access to Virtue.
 */
class PersonDeactivationCascadeTest extends IntegrationTestBase {

    private static final UUID TENANT = UUID.randomUUID();

    private final ObjectMapper json = new ObjectMapper();

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private OutboxRepository outbox;

    @Autowired
    private TransactionTemplate transactions;

    @Test
    @DisplayName("deactivating the person deactivates both profiles")
    void cascadesToBothProfiles() throws Exception {
        Person person = personWithBothProfiles();

        deactivatePerson(person.userId());

        Map<String, Object> view = readPerson(person.userId());
        assertThat(view.get("status")).isEqualTo("INACTIVE");
        assertThat(profileStatus(view, "client")).isEqualTo("INACTIVE");
        assertThat(profileStatus(view, "staff")).isEqualTo("INACTIVE");
    }

    @Test
    @DisplayName("both deactivations are published, so Auth learns about the employee one")
    void publishesBothDeactivations() throws Exception {
        Person person = personWithBothProfiles();

        deactivatePerson(person.userId());

        List<String> published = eventsMentioning(person.staffId(), person.clientId());
        assertThat(published).contains("people.staff.deactivated", "people.client.deactivated");
    }

    @Test
    @DisplayName("reactivating the person brings back neither profile")
    void reactivationCascadesToNothing() throws Exception {
        Person person = personWithBothProfiles();
        deactivatePerson(person.userId());

        MvcResult result = mockMvc.perform(post("/api/v1/people/{id}/activate", person.userId())
                .header("Authorization", bearer("users.update"))).andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        Map<String, Object> view = readPerson(person.userId());
        assertThat(view.get("status")).isEqualTo("ACTIVE");
        // Employment is not something you get back by being reinstated as a
        // member: that would hand back access nobody decided to hand back.
        assertThat(profileStatus(view, "staff")).isEqualTo("INACTIVE");
        assertThat(profileStatus(view, "client")).isEqualTo("INACTIVE");
    }

    @Test
    @DisplayName("a profile can be deactivated on its own, leaving the person and the other role")
    void oneRoleCanEndWithoutTheOther() throws Exception {
        Person person = personWithBothProfiles();

        mockMvc.perform(post("/api/v1/staff/{id}/deactivate", person.staffId())
                .header("Authorization", bearer("staff.update"))).andReturn();

        Map<String, Object> view = readPerson(person.userId());
        assertThat(view.get("status")).isEqualTo("ACTIVE");
        assertThat(profileStatus(view, "staff")).isEqualTo("INACTIVE");
        // She stops working here and carries on training here.
        assertThat(profileStatus(view, "client")).isEqualTo("ACTIVE");
    }

    @Test
    @DisplayName("a profile cannot be reactivated while its person is inactive")
    void profileCannotOutrankItsPerson() throws Exception {
        Person person = personWithBothProfiles();
        deactivatePerson(person.userId());

        MvcResult result = mockMvc.perform(post("/api/v1/clients/{id}/activate", person.clientId())
                .header("Authorization", bearer("clients.update"))).andReturn();

        // The database would refuse this at commit; refusing here says why.
        assertThat(result.getResponse().getStatus()).isEqualTo(422);
        assertThat(result.getResponse().getContentAsString()).contains("inactive");
    }

    private Person personWithBothProfiles() throws Exception {
        String email = "both-" + UUID.randomUUID() + "@northgym.com";
        String document = "DOC-" + UUID.randomUUID();

        MvcResult client = mockMvc.perform(post("/api/v1/clients")
                        .header("Authorization", bearer("clients.create"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"documentType":"CC","documentNumber":"%s","firstName":"Lucia",
                                 "lastName":"Pena","email":"%s"}
                                """.formatted(document, email)))
                .andReturn();
        assertThat(client.getResponse().getStatus()).isEqualTo(201);
        Map<String, Object> registered =
                json.readValue(client.getResponse().getContentAsString(), Map.class);

        MvcResult position = mockMvc.perform(post("/api/v1/positions")
                        .header("Authorization", bearer("positions.write"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Entrenadora-" + UUID.randomUUID() + "\"}"))
                .andReturn();
        String positionId = (String) json.readValue(
                position.getResponse().getContentAsString(), Map.class).get("positionId");

        // The same person, hired: one record, two roles.
        MvcResult staff = mockMvc.perform(post("/api/v1/staff")
                        .header("Authorization", bearer("staff.create"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"documentType":"CC","documentNumber":"%s","firstName":"Lucia",
                                 "lastName":"Pena","email":"%s","positionId":"%s"}
                                """.formatted(document, email, positionId)))
                .andReturn();
        assertThat(staff.getResponse().getStatus()).isEqualTo(201);
        Map<String, Object> employed =
                json.readValue(staff.getResponse().getContentAsString(), Map.class);

        assertThat(employed.get("userId"))
                .as("hiring an existing client must not create a second person")
                .isEqualTo(registered.get("userId"));

        return new Person(UUID.fromString((String) registered.get("userId")),
                UUID.fromString((String) registered.get("clientId")),
                UUID.fromString((String) employed.get("staffId")));
    }

    private void deactivatePerson(UUID userId) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/people/{id}/deactivate", userId)
                .header("Authorization", bearer("users.update"))).andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
    }

    private Map<String, Object> readPerson(UUID userId) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/v1/people/{id}", userId)
                        .header("Authorization", bearer("users.read")))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        return json.readValue(result.getResponse().getContentAsString(), Map.class);
    }

    private String profileStatus(Map<String, Object> view, String profile) {
        Map<String, Object> details = (Map<String, Object>) view.get(profile);
        return details == null ? null : (String) details.get("status");
    }

    private List<String> eventsMentioning(UUID... ids) {
        return transactions.execute(status -> outbox.findAll().stream()
                .filter(record -> {
                    for (UUID id : ids) {
                        if (record.getPayload().contains(id.toString())) {
                            return true;
                        }
                    }
                    return false;
                })
                .map(OutboxRecord::getEventType)
                .toList());
    }

    private String bearer(String... permissions) {
        return "Bearer " + TestTokens.forStaff(TENANT, UUID.randomUUID(), permissions);
    }

    private record Person(UUID userId, UUID clientId, UUID staffId) {
    }
}
