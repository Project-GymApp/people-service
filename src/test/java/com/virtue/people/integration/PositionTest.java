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

/**
 * Job titles: what someone does, never what they may do.
 *
 * <p>Withdrawing one is a decision about future hiring. The employees who hold
 * it keep it, because rewriting their records to tidy a list would falsify their
 * history (spec FR-023).
 */
class PositionTest extends IntegrationTestBase {

    private static final UUID TENANT = UUID.randomUUID();
    private static final UUID OTHER_GYM = UUID.randomUUID();

    private final ObjectMapper json = new ObjectMapper();

    @Autowired
    private MockMvc mockMvc;

    @Test
    @DisplayName("a job title name is unique within the gym, ignoring case")
    void nameIsUniquePerGym() throws Exception {
        String name = "Nutricionista-" + UUID.randomUUID();

        assertThat(create(TENANT, name).getResponse().getStatus()).isEqualTo(201);
        assertThat(create(TENANT, name).getResponse().getStatus()).isEqualTo(409);
        assertThat(create(TENANT, name.toUpperCase()).getResponse().getStatus()).isEqualTo(409);
    }

    @Test
    @DisplayName("two gyms may both have an Entrenador")
    void nameIsNotConstrainedAcrossGyms() throws Exception {
        String name = "Entrenador-" + UUID.randomUUID();

        assertThat(create(TENANT, name).getResponse().getStatus()).isEqualTo(201);
        assertThat(create(OTHER_GYM, name).getResponse().getStatus()).isEqualTo(201);
    }

    @Test
    @DisplayName("an inactive job title cannot be given to a new employee")
    void inactiveTitleIsUnassignable() throws Exception {
        UUID position = idOf(create(TENANT, "Coordinador-" + UUID.randomUUID()));
        deactivate(position);

        MvcResult hire = mockMvc.perform(post("/api/v1/staff")
                        .header("Authorization", bearer(TENANT, "staff.create"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"firstName":"Carlos","lastName":"Mora","email":"c-%s@gym.com",
                                 "positionId":"%s"}
                                """.formatted(UUID.randomUUID(), position)))
                .andReturn();

        assertThat(hire.getResponse().getStatus()).isEqualTo(422);
        assertThat(hire.getResponse().getContentAsString()).contains("inactive");
    }

    @Test
    @DisplayName("employees already holding a withdrawn title keep it unchanged")
    void existingHoldersAreUntouched() throws Exception {
        UUID position = idOf(create(TENANT, "Fisioterapeuta-" + UUID.randomUUID()));
        UUID staffId = hire(position);

        deactivate(position);

        Map<String, Object> employee = json.readValue(
                mockMvc.perform(get("/api/v1/staff/{id}", staffId)
                                .header("Authorization", bearer(TENANT, "staff.read")))
                        .andReturn().getResponse().getContentAsString(), Map.class);

        assertThat(employee.get("positionId")).isEqualTo(position.toString());
        assertThat(employee.get("status")).isEqualTo("ACTIVE");
    }

    @Test
    @DisplayName("a withdrawn title can be brought back")
    void deactivatedTitleCanBeReactivated() throws Exception {
        UUID position = idOf(create(TENANT, "Recepcion-" + UUID.randomUUID()));
        deactivate(position);

        MvcResult result = mockMvc.perform(post("/api/v1/positions/{id}/activate", position)
                .header("Authorization", bearer(TENANT, "positions.write"))).andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(result.getResponse().getContentAsString()).contains("ACTIVE");
    }

    @Test
    @DisplayName("listing filters by status and never leaves the gym")
    void listingIsScopedAndFilterable() throws Exception {
        String name = "Limpieza-" + UUID.randomUUID();
        idOf(create(TENANT, name));

        List<Map<String, Object>> active = list(TENANT, "?status=ACTIVE");
        assertThat(active).anySatisfy(position ->
                assertThat(position.get("name")).isEqualTo(name));

        List<Map<String, Object>> otherGym = list(OTHER_GYM, "");
        assertThat(otherGym).noneSatisfy(position ->
                assertThat(position.get("name")).isEqualTo(name));
    }

    @Test
    @DisplayName("no job title can be deleted")
    void titlesAreNeverDeleted() throws Exception {
        UUID position = idOf(create(TENANT, "Temporal-" + UUID.randomUUID()));

        MvcResult result = mockMvc.perform(
                        org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                                .delete("/api/v1/positions/{id}", position)
                                .header("Authorization", bearer(TENANT, "positions.write")))
                .andReturn();

        assertThat(result.getResponse().getStatus()).isIn(404, 405);
    }

    private MvcResult create(UUID tenantId, String name) throws Exception {
        return mockMvc.perform(post("/api/v1/positions")
                        .header("Authorization", bearer(tenantId, "positions.write"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + name + "\",\"department\":\"Operaciones\"}"))
                .andReturn();
    }

    private void deactivate(UUID positionId) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/positions/{id}/deactivate", positionId)
                .header("Authorization", bearer(TENANT, "positions.write"))).andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
    }

    private UUID hire(UUID positionId) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/staff")
                        .header("Authorization", bearer(TENANT, "staff.create"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"firstName":"Lucia","lastName":"Pena","email":"l-%s@gym.com",
                                 "positionId":"%s"}
                                """.formatted(UUID.randomUUID(), positionId)))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        return UUID.fromString((String) json.readValue(
                result.getResponse().getContentAsString(), Map.class).get("staffId"));
    }

    private List<Map<String, Object>> list(UUID tenantId, String query) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/v1/positions" + query)
                        .header("Authorization", bearer(tenantId, "positions.read")))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        return json.readValue(result.getResponse().getContentAsString(), List.class);
    }

    private UUID idOf(MvcResult created) throws Exception {
        assertThat(created.getResponse().getStatus()).isEqualTo(201);
        return UUID.fromString((String) json.readValue(
                created.getResponse().getContentAsString(), Map.class).get("positionId"));
    }

    private String bearer(UUID tenantId, String... permissions) {
        return "Bearer " + TestTokens.forStaff(tenantId, UUID.randomUUID(), permissions);
    }
}
