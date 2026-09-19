package com.virtue.people.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.virtue.people.support.FakeOrganization;
import com.virtue.people.support.IntegrationTestBase;
import com.virtue.people.support.TestTokens;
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
 * Where a person belongs, and what happens when the service that owns branches
 * cannot answer.
 *
 * <p>This is the one cross-service call this service makes, and it gates a
 * write, so it fails closed: no branch is ever recorded unvalidated (spec
 * FR-031, FR-032). Everything that does not need a branch keeps working while
 * Organization is down — that is the difference between a degraded service and a
 * stopped one.
 */
class MainBranchAssignmentTest extends IntegrationTestBase {

    private static final UUID TENANT = UUID.randomUUID();

    private final ObjectMapper json = new ObjectMapper();

    @Autowired
    private MockMvc mockMvc;

    @AfterEach
    void bringOrganizationBack() {
        FakeOrganization.restart();
    }

    @Test
    @DisplayName("an active branch is confirmed before it is recorded")
    void activeBranchIsAssigned() throws Exception {
        UUID branch = FakeOrganization.active();
        UUID clientId = registerClient();

        MvcResult result = assignBranch(clientId, branch);

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(read(clientId).get("mainBranchId")).isEqualTo(branch.toString());
    }

    @Test
    @DisplayName("an inactive branch is refused")
    void inactiveBranchIsRefused() throws Exception {
        UUID closed = FakeOrganization.inactive();
        UUID clientId = registerClient();

        MvcResult result = assignBranch(clientId, closed);

        // Clarification C1: a new assignment requires a branch the gym is still
        // operating. Existing assignments to a closed branch are a different
        // question, and they persist.
        assertThat(result.getResponse().getStatus()).isEqualTo(422);
        assertThat(read(clientId).get("mainBranchId")).isNull();
    }

    @Test
    @DisplayName("a branch that is not this gym's is refused as not found")
    void unknownBranchIsRefused() throws Exception {
        UUID clientId = registerClient();

        MvcResult result = assignBranch(clientId, FakeOrganization.unknown());

        assertThat(result.getResponse().getStatus()).isEqualTo(404);
        assertThat(read(clientId).get("mainBranchId")).isNull();
    }

    @Test
    @DisplayName("with Organization unreachable the assignment is refused, not guessed")
    void assignmentFailsClosedWhenOrganizationIsDown() throws Exception {
        UUID branch = FakeOrganization.active();
        UUID clientId = registerClient();
        FakeOrganization.stop();

        MvcResult result = assignBranch(clientId, branch);

        assertThat(result.getResponse().getStatus()).isEqualTo(503);
        assertThat(read(clientId).get("mainBranchId"))
                .as("nothing unvalidated was recorded")
                .isNull();
    }

    @Test
    @DisplayName("everything that does not need a branch works while Organization is down")
    void therestOfTheServiceKeepsWorking() throws Exception {
        FakeOrganization.stop();

        UUID clientId = registerClient();
        assertThat(clientId).isNotNull();

        MvcResult deactivated = mockMvc.perform(post("/api/v1/clients/{id}/deactivate", clientId)
                .header("Authorization", bearer("clients.update"))).andReturn();
        assertThat(deactivated.getResponse().getStatus()).isEqualTo(200);

        MvcResult searched = mockMvc.perform(get("/api/v1/clients")
                .header("Authorization", bearer("clients.read"))).andReturn();
        assertThat(searched.getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    @DisplayName("an assignment already recorded survives its branch being closed")
    void recordedAssignmentIsNotRewrittenWhenTheBranchCloses() throws Exception {
        UUID branch = FakeOrganization.active();
        UUID clientId = registerClient();
        assignBranch(clientId, branch);

        FakeOrganization.close(branch);

        // 002 promised deactivation never touches assignments, and this service
        // never re-validates one (spec FR-033a, FR-034). Moving people off a
        // closed branch is a deliberate operation, not a side effect.
        assertThat(read(clientId).get("mainBranchId")).isEqualTo(branch.toString());
        assertThat(read(clientId).get("status")).isEqualTo("ACTIVE");
    }

    private UUID registerClient() throws Exception {
        String body = """
                {"documentType":"CC","documentNumber":"%s","firstName":"Ana","lastName":"Ruiz",
                 "email":"branch-%s@example.com"}
                """.formatted("DOC-" + UUID.randomUUID(), UUID.randomUUID());

        MvcResult result = mockMvc.perform(post("/api/v1/clients")
                        .header("Authorization", bearer("clients.create"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        Map<String, Object> created =
                json.readValue(result.getResponse().getContentAsString(), Map.class);
        return UUID.fromString((String) created.get("clientId"));
    }

    private MvcResult assignBranch(UUID clientId, UUID branchId) throws Exception {
        return mockMvc.perform(put("/api/v1/clients/{id}/main-branch", clientId)
                        .header("Authorization", bearer("clients.update"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"branchId\":\"" + branchId + "\"}"))
                .andReturn();
    }

    private Map<String, Object> read(UUID clientId) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/v1/clients/{id}", clientId)
                        .header("Authorization", bearer("clients.read")))
                .andReturn();
        return json.readValue(result.getResponse().getContentAsString(), Map.class);
    }

    private String bearer(String... permissions) {
        return "Bearer " + TestTokens.forStaff(TENANT, UUID.randomUUID(), permissions);
    }
}
