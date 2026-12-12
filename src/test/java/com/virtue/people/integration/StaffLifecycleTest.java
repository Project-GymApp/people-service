package com.virtue.people.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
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
 * Employees: the people who actually use Virtue, and the records the platform's
 * whole access model rests on.
 *
 * <p>Deactivating one is not tidying. It is how someone loses access, and it has
 * to work whether or not the service that holds their credential is reachable
 * — otherwise a gym could not fire anyone during an Auth outage.
 */
class StaffLifecycleTest extends IntegrationTestBase {

    private static final UUID TENANT = UUID.randomUUID();

    private final ObjectMapper json = new ObjectMapper();

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private OutboxRepository outbox;

    @Autowired
    private TransactionTemplate transactions;

    @Test
    @DisplayName("an employee is registered against a job title")
    void registersAnEmployee() throws Exception {
        UUID position = createPosition("Recepcionista");

        Map<String, Object> employment = registerEmployee(position, newEmail());

        Map<String, Object> detail = read(UUID.fromString((String) employment.get("staffId")));
        assertThat(detail.get("positionName")).isEqualTo("Recepcionista");
        assertThat(detail.get("status")).isEqualTo("ACTIVE");
        assertThat(detail.get("hireDate")).isNotNull();
    }

    @Test
    @DisplayName("changing a job title changes nothing about what they may do")
    void jobTitleGrantsNothing() throws Exception {
        UUID trainer = createPosition("Entrenador-" + UUID.randomUUID());
        UUID manager = createPosition("Gerente-" + UUID.randomUUID());
        UUID staffId = UUID.fromString((String) registerEmployee(trainer, newEmail()).get("staffId"));

        MvcResult result = mockMvc.perform(patch("/api/v1/staff/{id}", staffId)
                        .header("Authorization", bearer("staff.update"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"positionId\":\"" + manager + "\"}"))
                .andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(read(staffId).get("positionId")).isEqualTo(manager.toString());
        // Permissions are roles and roles are Auth's: nothing in this response
        // or this service says anything about what they may now do.
        assertThat(result.getResponse().getContentAsString())
                .doesNotContain("permission", "role", "perms");
    }

    @Test
    @DisplayName("deactivating an employee publishes the fact Auth acts on")
    void deactivationPublishesForAuth() throws Exception {
        UUID position = createPosition("Recepcionista-" + UUID.randomUUID());
        UUID staffId = UUID.fromString((String) registerEmployee(position, newEmail()).get("staffId"));

        mockMvc.perform(post("/api/v1/staff/{id}/deactivate", staffId)
                .header("Authorization", bearer("staff.update"))).andReturn();

        assertThat(read(staffId).get("status")).isEqualTo("INACTIVE");
        assertThat(eventTypesFor(staffId)).contains("people.staff.deactivated");
    }

    @Test
    @DisplayName("deactivation succeeds with Auth unreachable, because it never calls it")
    void deactivationDoesNotNeedAuth() throws Exception {
        UUID position = createPosition("Entrenador-" + UUID.randomUUID());
        UUID staffId = UUID.fromString((String) registerEmployee(position, newEmail()).get("staffId"));

        // There is nothing to stop: this service has no Auth client at all, and
        // ArchitectureRulesTest fails the build if one appears. The fact travels
        // through the outbox, which survives Auth being down for as long as it
        // takes.
        MvcResult result = mockMvc.perform(post("/api/v1/staff/{id}/deactivate", staffId)
                .header("Authorization", bearer("staff.update"))).andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(unpublishedCountFor(staffId)).isPositive();
    }

    @Test
    @DisplayName("a deactivated employee can be reinstated")
    void reactivationRestoresTheSameRecord() throws Exception {
        UUID position = createPosition("Recepcionista-" + UUID.randomUUID());
        UUID staffId = UUID.fromString((String) registerEmployee(position, newEmail()).get("staffId"));

        mockMvc.perform(post("/api/v1/staff/{id}/deactivate", staffId)
                .header("Authorization", bearer("staff.update"))).andReturn();
        mockMvc.perform(post("/api/v1/staff/{id}/activate", staffId)
                .header("Authorization", bearer("staff.update"))).andReturn();

        Map<String, Object> detail = read(staffId);
        assertThat(detail.get("status")).isEqualTo("ACTIVE");
        assertThat(detail.get("staffId")).isEqualTo(staffId.toString());
    }

    @Test
    @DisplayName("an employee profile cannot be removed, only deactivated")
    void profileCannotBeRemoved() throws Exception {
        UUID position = createPosition("Entrenador-" + UUID.randomUUID());
        UUID staffId = UUID.fromString((String) registerEmployee(position, newEmail()).get("staffId"));

        MvcResult result = mockMvc.perform(
                        org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                                .delete("/api/v1/staff/{id}", staffId)
                                .header("Authorization", bearer("staff.update")))
                .andReturn();

        assertThat(result.getResponse().getStatus()).isIn(404, 405);
    }

    @Test
    @DisplayName("the same person hired twice is refused")
    void alreadyAnEmployeeIsRefused() throws Exception {
        UUID position = createPosition("Recepcionista-" + UUID.randomUUID());
        String email = newEmail();

        registerEmployee(position, email);
        MvcResult again = mockMvc.perform(post("/api/v1/staff")
                        .header("Authorization", bearer("staff.create"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(employeeBody(position, email)))
                .andReturn();

        assertThat(again.getResponse().getStatus()).isEqualTo(409);
        assertThat(again.getResponse().getContentAsString()).contains("already an employee");
    }

    @Test
    @DisplayName("the staff list is this gym's, searched by name prefix, document and email, and paged")
    void searchesAndPages() throws Exception {
        UUID position = createPosition("Busqueda-" + UUID.randomUUID());
        String tag = "zq" + UUID.randomUUID().toString().substring(0, 6);
        String email = newEmail();
        UUID first = UUID.fromString((String) registerEmployee(position, email).get("staffId"));
        UUID second = registerNamed(position, tag, "Uno", "DOC-" + tag);
        registerNamed(position, tag.toUpperCase(), "Dos", "DOC-" + tag + "-2");

        assertThat(ids(search("q=" + tag))).hasSize(2).contains(second.toString());
        assertThat(ids(search("document=DOC-" + tag))).containsExactly(second.toString());
        assertThat(ids(search("email=" + email.toUpperCase()))).containsExactly(first.toString());

        Map<String, Object> page = search("q=" + tag + "&limit=1");
        assertThat(ids(page)).hasSize(1);
        assertThat(page.get("nextCursor")).isNotNull();
        Map<String, Object> rest = search("q=" + tag + "&limit=1&cursor=" + page.get("nextCursor"));
        assertThat(ids(rest)).hasSize(1).doesNotContainAnyElementsOf(ids(page));
        assertThat(rest.get("nextCursor")).isNull();

        // Another gym's search does not see them.
        MvcResult other = mockMvc.perform(get("/api/v1/staff?q=" + tag).header("Authorization",
                        "Bearer " + TestTokens.forStaff(UUID.randomUUID(), UUID.randomUUID(), "staff.read")))
                .andReturn();
        assertThat(ids(json.readValue(other.getResponse().getContentAsString(), Map.class))).isEmpty();
    }

    private UUID registerNamed(UUID positionId, String firstName, String lastName, String document)
            throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/staff")
                        .header("Authorization", bearer("staff.create"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"documentType":"CC","documentNumber":"%s","firstName":"%s","lastName":"%s",
                                 "email":"%s","positionId":"%s"}
                                """.formatted(document, firstName, lastName, newEmail(), positionId)))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        return UUID.fromString((String) json.readValue(
                result.getResponse().getContentAsString(), Map.class).get("staffId"));
    }

    private Map<String, Object> search(String query) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/v1/staff?" + query)
                        .header("Authorization", bearer("staff.read")))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        return json.readValue(result.getResponse().getContentAsString(), Map.class);
    }

    @SuppressWarnings("unchecked")
    private static List<String> ids(Map<String, Object> page) {
        return ((List<Map<String, Object>>) page.get("items")).stream()
                .map(row -> (String) row.get("staffId")).toList();
    }

    private UUID createPosition(String name) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/positions")
                        .header("Authorization", bearer("positions.write"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + name + "\"}"))
                .andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        return UUID.fromString((String) json.readValue(
                result.getResponse().getContentAsString(), Map.class).get("positionId"));
    }

    private Map<String, Object> registerEmployee(UUID positionId, String email) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/staff")
                        .header("Authorization", bearer("staff.create"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(employeeBody(positionId, email)))
                .andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        return json.readValue(result.getResponse().getContentAsString(), Map.class);
    }

    private String employeeBody(UUID positionId, String email) {
        return """
                {"documentType":"CC","documentNumber":"%s","firstName":"Carlos","lastName":"Mora",
                 "email":"%s","positionId":"%s"}
                """.formatted("DOC-" + UUID.randomUUID(), email, positionId);
    }

    private Map<String, Object> read(UUID staffId) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/v1/staff/{id}", staffId)
                        .header("Authorization", bearer("staff.read")))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        return json.readValue(result.getResponse().getContentAsString(), Map.class);
    }

    private List<String> eventTypesFor(UUID staffId) {
        return transactions.execute(status -> outbox.findAll().stream()
                .filter(record -> record.getPayload().contains(staffId.toString()))
                .map(OutboxRecord::getEventType)
                .toList());
    }

    private long unpublishedCountFor(UUID staffId) {
        return transactions.execute(status -> outbox.findAll().stream()
                .filter(record -> record.getPayload().contains(staffId.toString()))
                .filter(record -> record.getPublishedAt() == null)
                .count());
    }

    private String newEmail() {
        return "staff-" + UUID.randomUUID() + "@northgym.com";
    }

    private String bearer(String... permissions) {
        return "Bearer " + TestTokens.forStaff(TENANT, UUID.randomUUID(), permissions);
    }
}
