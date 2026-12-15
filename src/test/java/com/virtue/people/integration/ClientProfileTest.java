package com.virtue.people.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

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
import tools.jackson.databind.ObjectMapper;

/** 013 FR-020: a client reads their own profile, and only their own. */
class ClientProfileTest extends IntegrationTestBase {

    private static final UUID TENANT = UUID.randomUUID();

    private final ObjectMapper json = new ObjectMapper();

    @Autowired
    private MockMvc mockMvc;

    @Test
    @SuppressWarnings("unchecked")
    @DisplayName("the client in the session sees their record and the gym's fields they answered, by label")
    void readsOwnProfile() throws Exception {
        String field = "goal" + UUID.randomUUID().toString().substring(0, 8);
        String empty = "unused" + UUID.randomUUID().toString().substring(0, 8);
        defineField(field, "Objetivo");
        defineField(empty, "Lesiones");
        String email = "client-" + UUID.randomUUID() + "@example.com";
        UUID clientId = register(email, "{\"" + field + "\":\"Tonificar\"}");

        Map<String, Object> profile = profile(TENANT, clientId, 200);

        assertThat(profile).containsEntry("firstName", "Ana").containsEntry("lastName", "Ruiz")
                .containsEntry("documentType", "CC").containsEntry("email", email)
                .containsEntry("phone", "+57 300 000 0000").containsKey("mainBranchId");
        assertThat(profile).doesNotContainKeys("notes", "emergencyContactName", "clientId", "userId");
        List<Object> fields = (List<Object>) profile.get("fields");
        assertThat(fields).contains(Map.of("label", "Objetivo", "value", "Tonificar"))
                .noneMatch(f -> ((Map<?, ?>) f).get("label").equals("Lesiones"));
    }

    @Test
    @DisplayName("a client of another gym is not found, never shown")
    void anotherGymsClientIsNotFound() throws Exception {
        UUID clientId = register("client-" + UUID.randomUUID() + "@example.com", "{}");
        profile(UUID.randomUUID(), clientId, 404);
    }

    @Test
    @DisplayName("FR-040, FR-041: two clients of one gym each see only themself, whatever the address names")
    void eachClientSeesOnlyThemself() throws Exception {
        String anaEmail = "client-" + UUID.randomUUID() + "@example.com";
        String otherEmail = "client-" + UUID.randomUUID() + "@example.com";
        UUID ana = register(anaEmail, "{}");
        UUID other = register(otherEmail, "{}");

        assertThat(profile(TENANT, ana, 200)).containsEntry("email", anaEmail);
        assertThat(profile(TENANT, other, 200)).containsEntry("email", otherEmail);
        // The client comes from the token alone: an id in the query is ignored.
        MvcResult named = mockMvc.perform(get("/api/v1/me/profile").param("clientId", other.toString())
                        .header("Authorization", "Bearer " + TestTokens.forClient(TENANT, ana)))
                .andReturn();
        assertThat(named.getResponse().getContentAsString()).contains(anaEmail).doesNotContain(otherEmail);
        // A token naming no client of this gym finds nothing.
        profile(TENANT, UUID.randomUUID(), 404);
    }

    private Map<String, Object> profile(UUID tenant, UUID clientId, int status) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/v1/me/profile")
                        .header("Authorization", "Bearer " + TestTokens.forClient(tenant, clientId)))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(status);
        return status == 200 ? json.readValue(result.getResponse().getContentAsString(), Map.class) : Map.of();
    }

    private void defineField(String name, String label) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/person-fields")
                        .header("Authorization", bearer("user_fields.write"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + name + "\",\"label\":\"" + label + "\",\"type\":\"TEXT\"}"))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
    }

    private UUID register(String email, String customFields) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/clients")
                        .header("Authorization", bearer("clients.create"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"documentType":"CC","documentNumber":"%s","firstName":"Ana","lastName":"Ruiz",
                                 "email":"%s","phone":"+57 300 000 0000","notes":"Private",
                                 "emergencyContactName":"Bruno Ruiz","emergencyContactPhone":"+57 300 111 1111",
                                 "customFields":%s}
                                """.formatted("DOC-" + UUID.randomUUID(), email, customFields)))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        return UUID.fromString((String) json.readValue(result.getResponse().getContentAsString(), Map.class).get("clientId"));
    }

    private String bearer(String... permissions) {
        return "Bearer " + TestTokens.forStaff(TENANT, UUID.randomUUID(), permissions);
    }
}
