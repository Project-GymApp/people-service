package com.virtue.people.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.virtue.people.events.OutboxRecord;
import com.virtue.people.events.OutboxRepository;
import com.virtue.people.security.InternalTenantFilter;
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

/** 013 FR-026–FR-028: a client changes their own phone at once, and their email through Auth (C36). */
class ClientOwnContactTest extends IntegrationTestBase {

    private static final UUID TENANT = UUID.randomUUID();

    private final ObjectMapper json = new ObjectMapper();

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private OutboxRepository outbox;

    @Autowired
    private TransactionTemplate transactions;

    @Test
    @DisplayName("the phone changes at once, recorded as the staff's change would be, with the client as actor")
    void changesOwnPhone() throws Exception {
        UUID clientId = register("client-" + UUID.randomUUID() + "@example.com");

        MvcResult res = changePhone(clientId, "{\"phone\":\" +57 311 222 3333 \"}");

        assertThat(res.getResponse().getStatus()).isEqualTo(200);
        assertThat(json.readValue(res.getResponse().getContentAsString(), Map.class)).containsEntry("phone", "+57 311 222 3333");
        assertThat(updatesOf(clientId)).singleElement().satisfies(p -> assertThat(p)
                .contains("\"actorType\":\"CLIENT\"", "\"actorStaffId\":null", "\"changedFields\":[\"person\"]")
                .doesNotContain("311"));
    }

    @Test
    @DisplayName("any field but the phone, or an empty phone, is refused and changes nothing")
    void refusesOtherFields() throws Exception {
        UUID clientId = register("client-" + UUID.randomUUID() + "@example.com");

        for (String body : List.of("{\"phone\":\"1\",\"firstName\":\"Eva\"}", "{\"email\":\"x@example.com\"}",
                "{\"phone\":\"  \"}", "{}", "{\"phone\":3}")) {
            assertThat(changePhone(clientId, body).getResponse().getStatus()).as(body).isEqualTo(400);
        }
        assertThat(updatesOf(clientId)).isEmpty();
        // A staff session is not a client session.
        assertThat(mockMvc.perform(patch("/api/v1/me/profile")
                        .header("Authorization", "Bearer " + TestTokens.forStaff(TENANT, UUID.randomUUID(), "clients.update"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"phone\":\"1\"}"))
                .andReturn().getResponse().getStatus()).isEqualTo(401);
    }

    @Test
    @DisplayName("C36 sets the address; one another person holds is 409; another gym's client is 404")
    void setsEmailForAuth() throws Exception {
        String taken = "taken-" + UUID.randomUUID() + "@example.com";
        register(taken);
        UUID clientId = register("client-" + UUID.randomUUID() + "@example.com");
        String fresh = "new-" + UUID.randomUUID() + "@example.com";

        assertThat(setEmail(TENANT, clientId, fresh)).isEqualTo(204);
        assertThat(profileEmail(clientId)).isEqualTo(fresh);
        assertThat(updatesOf(clientId)).singleElement().satisfies(p -> assertThat(p)
                .contains("\"actorType\":\"CLIENT\"").doesNotContain(fresh));

        assertThat(setEmail(TENANT, clientId, taken)).isEqualTo(409);
        assertThat(profileEmail(clientId)).isEqualTo(fresh);
        assertThat(setEmail(UUID.randomUUID(), clientId, "other-" + UUID.randomUUID() + "@example.com")).isEqualTo(404);
        assertThat(setEmail(TENANT, clientId, "not an address")).isEqualTo(400);
    }

    private MvcResult changePhone(UUID clientId, String body) throws Exception {
        return mockMvc.perform(patch("/api/v1/me/profile")
                        .header("Authorization", "Bearer " + TestTokens.forClient(TENANT, clientId))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andReturn();
    }

    private int setEmail(UUID tenant, UUID clientId, String email) throws Exception {
        return mockMvc.perform(put("/internal/v1/clients/{id}/email", clientId)
                        .header("Authorization", TestTokens.serviceBearer())
                        .header(InternalTenantFilter.TENANT_HEADER, tenant.toString())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"email\":\"" + email + "\"}"))
                .andReturn().getResponse().getStatus();
    }

    private String profileEmail(UUID clientId) throws Exception {
        MvcResult res = mockMvc.perform(get("/api/v1/me/profile")
                        .header("Authorization", "Bearer " + TestTokens.forClient(TENANT, clientId)))
                .andReturn();
        return (String) json.readValue(res.getResponse().getContentAsString(), Map.class).get("email");
    }

    /** This client's people.client.updated payloads, whitespace removed (jsonb renders its own). */
    private List<String> updatesOf(UUID clientId) {
        return transactions.execute(status -> outbox.findAll().stream()
                .filter(r -> TENANT.equals(r.getTenantId()) && r.getEventType().equals("people.client.updated"))
                .map(OutboxRecord::getPayload)
                .map(p -> p.replaceAll("\\s", ""))
                .filter(p -> p.contains(clientId.toString()))
                .toList());
    }

    private UUID register(String email) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/clients")
                        .header("Authorization", "Bearer " + TestTokens.forStaff(TENANT, UUID.randomUUID(), "clients.create"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"documentType":"CC","documentNumber":"%s","firstName":"Ana","lastName":"Ruiz",
                                 "email":"%s","phone":"+57 300 000 0000"}
                                """.formatted("DOC-" + UUID.randomUUID(), email)))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        return UUID.fromString((String) json.readValue(result.getResponse().getContentAsString(), Map.class).get("clientId"));
    }
}
