package com.virtue.people.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.virtue.people.events.OutboxRecord;
import com.virtue.people.events.OutboxRepository;
import com.virtue.people.support.FakeOrganization;
import com.virtue.people.support.IntegrationTestBase;
import com.virtue.people.support.TestTokens;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

/**
 * Clarification C1's cleanup path, end to end: a branch closes, its people stay
 * put, the gym lists them and moves them somewhere else.
 *
 * <p>The asymmetry this proves is the one Kevin asked for — closing a branch
 * changes nobody's record, and a person only moves because somebody decided they
 * should.
 */
class BranchMoveTest extends IntegrationTestBase {

    private static final UUID TENANT = UUID.randomUUID();

    private final ObjectMapper json = new ObjectMapper();

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private OutboxRepository outbox;

    @Autowired
    private TransactionTemplate transactions;

    @Test
    @DisplayName("a closed branch keeps its people, and they stay fully operable")
    void closingABranchChangesNobody() throws Exception {
        UUID branch = FakeOrganization.active();
        UUID clientId = registerClient(branch);

        FakeOrganization.close(branch);

        Map<String, Object> client = readClient(clientId);
        assertThat(client.get("mainBranchId")).isEqualTo(branch.toString());
        assertThat(client.get("status")).isEqualTo("ACTIVE");

        // Still editable while pointing at a closed branch: an inactive branch
        // must not quietly freeze a member's record (spec FR-033b).
        MvcResult edited = mockMvc.perform(
                        org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                                .patch("/api/v1/clients/{id}", clientId)
                                .header("Authorization", bearer("clients.update"))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"phone\":\"+57 300 222 2222\"}"))
                .andReturn();
        assertThat(edited.getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    @DisplayName("the gym can list who is still on a closed branch")
    void listsPeopleOnAClosedBranch() throws Exception {
        UUID branch = FakeOrganization.active();
        UUID clientId = registerClient(branch);
        UUID staffId = registerEmployee(branch);
        FakeOrganization.close(branch);

        List<Map<String, Object>> assigned = assignedTo(branch, "");

        assertThat(assigned).hasSize(2);
        assertThat(assigned).extracting(row -> row.get("profileId"))
                .contains(clientId.toString(), staffId.toString());
        assertThat(assigned).allSatisfy(row ->
                assertThat(row.get("displayName")).isNotNull());
    }

    @Test
    @DisplayName("the list filters by profile type and status")
    void listFiltersByTypeAndStatus() throws Exception {
        UUID branch = FakeOrganization.active();
        registerClient(branch);
        UUID staffId = registerEmployee(branch);

        List<Map<String, Object>> onlyStaff = assignedTo(branch, "&profileType=STAFF");
        assertThat(onlyStaff).hasSize(1);
        assertThat(onlyStaff.getFirst().get("profileId")).isEqualTo(staffId.toString());

        List<Map<String, Object>> onlyActive = assignedTo(branch, "&status=ACTIVE");
        assertThat(onlyActive).hasSize(2);
    }

    @Test
    @DisplayName("many people move in one operation, and only their branch changes")
    void movesManyAtOnce() throws Exception {
        UUID closed = FakeOrganization.active();
        UUID open = FakeOrganization.active();
        UUID clientA = registerClient(closed);
        UUID clientB = registerClient(closed);
        UUID staffId = registerEmployee(closed);
        FakeOrganization.close(closed);

        Map<String, Object> before = readClient(clientA);
        Map<String, Object> result = move(open, List.of(clientA, clientB), List.of(staffId));

        assertThat(result.get("moved")).isEqualTo(3);
        assertThat(result.get("skipped")).isEqualTo(0);

        Map<String, Object> after = readClient(clientA);
        assertThat(after.get("mainBranchId")).isEqualTo(open.toString());
        // Nothing else about them changed (spec FR-039e).
        assertThat(after.get("status")).isEqualTo(before.get("status"));
        assertThat(after.get("email")).isEqualTo(before.get("email"));
        assertThat(after.get("registrationDate")).isEqualTo(before.get("registrationDate"));
        assertThat(assignedTo(closed, "")).isEmpty();
    }

    @Test
    @DisplayName("each moved person produces exactly one branch-changed fact")
    void publishesOnePerPersonMoved() throws Exception {
        UUID from = FakeOrganization.active();
        UUID to = FakeOrganization.active();
        UUID clientId = registerClient(from);

        move(to, List.of(clientId), List.of());

        List<String> events = eventsFor(clientId).stream()
                .filter(type -> type.equals("people.client.branchChanged"))
                .toList();
        assertThat(events).hasSize(1);
    }

    @Test
    @DisplayName("someone already on the target is skipped and produces no fact")
    void alreadyOnTargetIsSkipped() throws Exception {
        UUID branch = FakeOrganization.active();
        UUID clientId = registerClient(branch);

        Map<String, Object> result = move(branch, List.of(clientId), List.of());

        assertThat(result.get("moved")).isEqualTo(0);
        assertThat(result.get("skipped")).isEqualTo(1);
        assertThat(eventsFor(clientId))
                .doesNotContain("people.client.branchChanged");
    }

    @Test
    @DisplayName("an inactive person moves as readily as an active one")
    void inactiveProfilesAreMovable() throws Exception {
        UUID closed = FakeOrganization.active();
        UUID open = FakeOrganization.active();
        UUID clientId = registerClient(closed);

        mockMvc.perform(post("/api/v1/clients/{id}/deactivate", clientId)
                .header("Authorization", bearer("clients.update"))).andReturn();
        FakeOrganization.close(closed);

        Map<String, Object> result = move(open, List.of(clientId), List.of());

        // Otherwise the people who left would be stranded on a closed branch for
        // good, and the gym's records would never be tidy (spec FR-039f).
        assertThat(result.get("moved")).isEqualTo(1);
        assertThat(readClient(clientId).get("mainBranchId")).isEqualTo(open.toString());
        assertThat(readClient(clientId).get("status")).isEqualTo("INACTIVE");
    }

    private UUID registerClient(UUID branchId) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/clients")
                        .header("Authorization", bearer("clients.create"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"documentType":"CC","documentNumber":"%s","firstName":"Ana",
                                 "lastName":"Ruiz","email":"move-%s@example.com",
                                 "mainBranchId":"%s"}
                                """.formatted("DOC-" + UUID.randomUUID(), UUID.randomUUID(),
                                branchId)))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        return UUID.fromString((String) json.readValue(
                result.getResponse().getContentAsString(), Map.class).get("clientId"));
    }

    private UUID registerEmployee(UUID branchId) throws Exception {
        MvcResult position = mockMvc.perform(post("/api/v1/positions")
                        .header("Authorization", bearer("positions.write"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Movible-" + UUID.randomUUID() + "\"}"))
                .andReturn();
        String positionId = (String) json.readValue(
                position.getResponse().getContentAsString(), Map.class).get("positionId");

        MvcResult result = mockMvc.perform(post("/api/v1/staff")
                        .header("Authorization", bearer("staff.create"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"firstName":"Carlos","lastName":"Mora",
                                 "email":"movestaff-%s@example.com","positionId":"%s",
                                 "mainBranchId":"%s"}
                                """.formatted(UUID.randomUUID(), positionId, branchId)))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        return UUID.fromString((String) json.readValue(
                result.getResponse().getContentAsString(), Map.class).get("staffId"));
    }

    private List<Map<String, Object>> assignedTo(UUID branchId, String extra) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/v1/people?branchId=" + branchId + extra)
                        .header("Authorization", bearer("users.read")))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        return json.readValue(result.getResponse().getContentAsString(), List.class);
    }

    private Map<String, Object> move(UUID target, List<UUID> clientIds, List<UUID> staffIds)
            throws Exception {
        String body = """
                {"targetBranchId":"%s","clientIds":[%s],"staffIds":[%s]}
                """.formatted(target, quoted(clientIds), quoted(staffIds));

        MvcResult result = mockMvc.perform(post("/api/v1/people/main-branch/move")
                        .header("Authorization", bearer("clients.update", "staff.update"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        return json.readValue(result.getResponse().getContentAsString(), Map.class);
    }

    private String quoted(List<UUID> ids) {
        return ids.stream().map(id -> "\"" + id + "\"").collect(Collectors.joining(","));
    }

    private Map<String, Object> readClient(UUID clientId) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/v1/clients/{id}", clientId)
                        .header("Authorization", bearer("clients.read")))
                .andReturn();
        return json.readValue(result.getResponse().getContentAsString(), Map.class);
    }

    private List<String> eventsFor(UUID profileId) {
        return transactions.execute(status -> outbox.findAll().stream()
                .filter(record -> record.getPayload().contains(profileId.toString()))
                .map(OutboxRecord::getEventType)
                .toList());
    }

    private String bearer(String... permissions) {
        return "Bearer " + TestTokens.forStaff(TENANT, UUID.randomUUID(), permissions);
    }
}
