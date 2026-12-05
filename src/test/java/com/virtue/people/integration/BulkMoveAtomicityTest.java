package com.virtue.people.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.virtue.people.support.FakeOrganization;
import com.virtue.people.support.IntegrationTestBase;
import com.virtue.people.support.TestTokens;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.ObjectMapper;

/**
 * Every way a bulk move can be refused, and the one thing that must be true of
 * all of them: <strong>nobody moves</strong>.
 *
 * <p>Atomicity is what makes the operation safe to retry. A partially applied
 * move would leave the gym unable to tell what still needed doing, and the
 * obvious remedy — running it again — would be guesswork.
 */
class BulkMoveAtomicityTest extends IntegrationTestBase {

    private static final UUID TENANT = UUID.randomUUID();

    private final ObjectMapper json = new ObjectMapper();

    @Autowired
    private MockMvc mockMvc;

    @AfterEach
    void bringOrganizationBack() {
        FakeOrganization.restart();
    }

    @Test
    @DisplayName("an inactive target moves nobody")
    void inactiveTargetMovesNobody() throws Exception {
        UUID from = FakeOrganization.active();
        UUID closed = FakeOrganization.inactive();
        UUID clientId = registerClient(from);

        MvcResult result = attemptMove(closed, List.of(clientId));

        assertThat(result.getResponse().getStatus()).isEqualTo(422);
        assertThat(branchOf(clientId)).isEqualTo(from.toString());
    }

    @Test
    @DisplayName("a target belonging to another gym moves nobody")
    void foreignTargetMovesNobody() throws Exception {
        UUID from = FakeOrganization.active();
        UUID clientId = registerClient(from);

        MvcResult result = attemptMove(FakeOrganization.unknown(), List.of(clientId));

        assertThat(result.getResponse().getStatus()).isEqualTo(404);
        assertThat(branchOf(clientId)).isEqualTo(from.toString());
    }

    @Test
    @DisplayName("one unmovable person in the selection moves nobody")
    void oneBadIdentifierMovesNobody() throws Exception {
        UUID from = FakeOrganization.active();
        UUID to = FakeOrganization.active();
        UUID clientId = registerClient(from);

        MvcResult result = attemptMove(to, List.of(clientId, UUID.randomUUID()));

        assertThat(result.getResponse().getStatus()).isEqualTo(404);
        // The valid half of the selection is untouched: either all of it applies
        // or none of it does.
        assertThat(branchOf(clientId)).isEqualTo(from.toString());
    }

    @Test
    @DisplayName("more than five hundred identifiers is refused, not truncated")
    void oversizedSelectionIsRefused() throws Exception {
        UUID to = FakeOrganization.active();
        List<UUID> tooMany = IntStream.range(0, 501)
                .mapToObj(i -> UUID.randomUUID())
                .toList();

        MvcResult result = attemptMove(to, tooMany);

        assertThat(result.getResponse().getStatus()).isEqualTo(422);
        assertThat(result.getResponse().getContentAsString()).contains("500");
    }

    @Test
    @DisplayName("an empty selection is refused rather than reported as success")
    void emptySelectionIsRefused() throws Exception {
        UUID to = FakeOrganization.active();

        MvcResult result = attemptMove(to, List.of());

        assertThat(result.getResponse().getStatus()).isEqualTo(422);
    }

    @Test
    @DisplayName("with Organization unreachable the move is refused, not guessed")
    void moveFailsClosedWhenOrganizationIsDown() throws Exception {
        UUID from = FakeOrganization.active();
        UUID to = FakeOrganization.active();
        UUID clientId = registerClient(from);
        FakeOrganization.stop();

        MvcResult result = attemptMove(to, List.of(clientId));

        assertThat(result.getResponse().getStatus()).isEqualTo(503);
        assertThat(branchOf(clientId)).isEqualTo(from.toString());
    }

    @Test
    @DisplayName("two hundred people move in one operation, inside the SC-023 budget")
    void movesTwoHundredQuickly() throws Exception {
        UUID from = FakeOrganization.active();
        UUID to = FakeOrganization.active();

        List<UUID> clients = new ArrayList<>();
        for (int i = 0; i < 200; i++) {
            clients.add(registerClient(from));
        }

        Instant started = Instant.now();
        MvcResult result = attemptMove(to, clients);
        Duration took = Duration.between(started, Instant.now());

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(json.readValue(result.getResponse().getContentAsString(), Map.class)
                .get("moved")).isEqualTo(200);
        // The budget is a minute. One short transaction of primary-key updates
        // should be nowhere near it, and if it ever is, something has changed
        // that deserves noticing.
        assertThat(took).isLessThan(Duration.ofSeconds(60));
    }

    private UUID registerClient(UUID branchId) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/clients")
                        .header("Authorization", bearer("clients.create"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"firstName":"Ana","lastName":"Ruiz",
                                 "email":"bulk-%s@example.com","mainBranchId":"%s"}
                                """.formatted(UUID.randomUUID(), branchId)))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        return UUID.fromString((String) json.readValue(
                result.getResponse().getContentAsString(), Map.class).get("clientId"));
    }

    private MvcResult attemptMove(UUID target, List<UUID> clientIds) throws Exception {
        String ids = clientIds.stream().map(id -> "\"" + id + "\"")
                .collect(Collectors.joining(","));
        return mockMvc.perform(post("/api/v1/people/main-branch/move")
                        .header("Authorization", bearer("clients.update", "staff.update"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"targetBranchId\":\"" + target + "\",\"clientIds\":["
                                + ids + "]}"))
                .andReturn();
    }

    private String branchOf(UUID clientId) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/v1/clients/{id}", clientId)
                        .header("Authorization", bearer("clients.read")))
                .andReturn();
        return (String) json.readValue(result.getResponse().getContentAsString(), Map.class)
                .get("mainBranchId");
    }

    private String bearer(String... permissions) {
        return "Bearer " + TestTokens.forStaff(TENANT, UUID.randomUUID(), permissions);
    }
}
