package com.virtue.people.contract;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.virtue.people.security.InternalTenantFilter;
import com.virtue.people.support.IntegrationTestBase;
import com.virtue.people.support.TestTokens;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.ObjectMapper;

/**
 * Contract C22 (009) - the gym's clients for Reporting, listed and counted.
 * Exactly the contract's fields: no document, contact, birth date or custom
 * field ever leaves through it (009 Clarification Q2).
 */
class ClientListContractTest extends IntegrationTestBase {

    private static UUID gymA;
    private static UUID gymB;
    private static final List<UUID> gymAClients = new ArrayList<>();
    private static UUID inactiveClient;

    private final ObjectMapper json = new ObjectMapper();

    @Autowired
    private MockMvc mockMvc;

    @BeforeEach
    void seed() throws Exception {
        if (gymA != null) {
            return;
        }
        gymA = UUID.randomUUID();
        gymB = UUID.randomUUID();
        for (String first : List.of("Carla", "andres", "Beatriz")) {
            gymAClients.add(register(gymA, first));
        }
        inactiveClient = gymAClients.get(2);
        mockMvc.perform(post("/api/v1/clients/{id}/deactivate", inactiveClient)
                .header("Authorization", "Bearer " + TestTokens.forStaff(gymA, UUID.randomUUID(), "clients.update")));
        register(gymB, "Zoe");
    }

    @Test
    @DisplayName("lists the gym's clients by name with exactly the contract's fields")
    void listsByNameWithExactFields() throws Exception {
        Map<String, Object> page = read(gymA, get("/internal/v1/clients"));

        List<Map<String, Object>> items = items(page);
        assertThat(items).extracting(i -> i.get("displayName"))
                .containsExactly("andres Diaz", "Beatriz Diaz", "Carla Diaz");
        for (Map<String, Object> item : items) {
            assertThat(item.keySet()).containsExactlyInAnyOrder(
                    "clientId", "displayName", "status", "mainBranchId", "registrationDate");
        }
        assertThat(page.get("nextCursor")).isNull();
    }

    @Test
    @DisplayName("no document, contact or personal detail appears in the response")
    void noPersonalDetail() throws Exception {
        String body = internal(gymA, get("/internal/v1/clients")).getResponse().getContentAsString();

        assertThat(body).doesNotContain("DOC-", "@example.com", "+57", "Calle 1", "Bruno", "Prefers mornings");
    }

    @Test
    @DisplayName("pages by limit and cursor without repeating or skipping anyone")
    void pages() throws Exception {
        Map<String, Object> first = read(gymA, get("/internal/v1/clients").param("limit", "2"));
        Map<String, Object> second = read(gymA, get("/internal/v1/clients").param("limit", "2")
                .param("cursor", (String) first.get("nextCursor")));

        assertThat(items(first)).hasSize(2);
        assertThat(items(second)).hasSize(1);
        assertThat(second.get("nextCursor")).isNull();
        List<Object> all = new ArrayList<>();
        items(first).forEach(i -> all.add(i.get("clientId")));
        items(second).forEach(i -> all.add(i.get("clientId")));
        assertThat(all).containsExactlyInAnyOrderElementsOf(gymAClients.stream().map(UUID::toString).toList());
    }

    @Test
    @DisplayName("filters by status")
    void filtersByStatus() throws Exception {
        assertThat(items(read(gymA, get("/internal/v1/clients").param("status", "INACTIVE"))))
                .extracting(i -> i.get("clientId")).containsExactly(inactiveClient.toString());
    }

    @Test
    @DisplayName("counts active and inactive clients, for the gym and by main branch")
    void counts() throws Exception {
        Map<String, Object> gym = read(gymA, get("/internal/v1/clients/counts"));
        Map<String, Object> byBranch = read(gymA, get("/internal/v1/clients/counts").param("groupBy", "mainBranch"));

        List<?> groups = (List<?>) gym.get("groups");
        assertThat(groups).hasSize(1);
        Map<?, ?> only = (Map<?, ?>) groups.get(0);
        assertThat(only.get("mainBranchId")).isNull();
        assertThat(only.get("active")).isEqualTo(2);
        assertThat(only.get("inactive")).isEqualTo(1);
        // These clients have no main branch: one group, keyed by null.
        assertThat((List<?>) byBranch.get("groups")).hasSize(1);
    }

    @Test
    @DisplayName("another gym's clients never appear, listed or counted")
    void otherGymsAbsent() throws Exception {
        assertThat(items(read(gymB, get("/internal/v1/clients"))))
                .extracting(i -> i.get("displayName")).containsExactly("Zoe Diaz");
        assertThat(read(gymB, get("/internal/v1/clients/counts")).get("groups").toString())
                .contains("active=1", "inactive=0");
    }

    @Test
    @DisplayName("refuses a malformed limit, cursor, status or grouping")
    void refusesMalformed() throws Exception {
        assertThat(status(gymA, get("/internal/v1/clients").param("limit", "201"))).isEqualTo(400);
        assertThat(status(gymA, get("/internal/v1/clients").param("cursor", "x"))).isEqualTo(400);
        assertThat(status(gymA, get("/internal/v1/clients").param("status", "DELETED"))).isEqualTo(400);
        assertThat(status(gymA, get("/internal/v1/clients/counts").param("groupBy", "city"))).isEqualTo(400);
    }

    private UUID register(UUID gym, String firstName) throws Exception {
        MvcResult created = mockMvc.perform(post("/api/v1/clients")
                        .header("Authorization", "Bearer " + TestTokens.forStaff(gym, UUID.randomUUID(), "clients.create"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"documentType":"CC","documentNumber":"%s","firstName":"%s",
                                 "lastName":"Diaz","email":"c-%s@example.com",
                                 "phone":"+57 300 000 0000","address":"Calle 1",
                                 "emergencyContactName":"Bruno","notes":"Prefers mornings"}
                                """.formatted("DOC-" + UUID.randomUUID(), firstName, UUID.randomUUID())))
                .andReturn();
        return UUID.fromString((String) json.readValue(
                created.getResponse().getContentAsString(), Map.class).get("clientId"));
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> items(Map<String, Object> page) {
        return (List<Map<String, Object>>) page.get("items");
    }

    private Map<String, Object> read(UUID gym, MockHttpServletRequestBuilder request) throws Exception {
        MvcResult result = internal(gym, request);
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        return json.readValue(result.getResponse().getContentAsString(), Map.class);
    }

    private int status(UUID gym, MockHttpServletRequestBuilder request) throws Exception {
        return internal(gym, request).getResponse().getStatus();
    }

    private MvcResult internal(UUID gym, MockHttpServletRequestBuilder request) throws Exception {
        return mockMvc.perform(request.header("Authorization", TestTokens.serviceBearer())
                .header(InternalTenantFilter.TENANT_HEADER, gym.toString())).andReturn();
    }
}
