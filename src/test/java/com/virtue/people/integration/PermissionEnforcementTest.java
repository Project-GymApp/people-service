package com.virtue.people.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.virtue.people.support.FakeOrganization;
import com.virtue.people.support.IntegrationTestBase;
import com.virtue.people.support.TestTokens;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/**
 * Every operation's permission check, covered by a test.
 *
 * <p>Each operation is attempted twice: once with a token carrying no
 * permissions, and once carrying the wrong one. Both must be refused, and by
 * this service itself — the request reaches its own handler directly, with no
 * edge or gateway in front of it, because a service that relies on someone else
 * having checked is a service with no authorization at all.
 *
 * <p>403 rather than 404 here is correct: the caller is refused for what they
 * may do, not told anything about what exists. The 404 rule applies to records
 * belonging to another gym, which is a different question and has its own suite.
 */
class PermissionEnforcementTest extends IntegrationTestBase {

    private final UUID tenant = UUID.randomUUID();

    @Autowired
    private MockMvc mockMvc;

    /** One operation per surface, each paired with the code that gates it. */
    private List<Guarded> operations() {
        return List.of(
                new Guarded("register a client", "clients.create",
                        MockMvcRequestBuilders.post("/api/v1/clients")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"firstName\":\"Ana\",\"lastName\":\"Ruiz\"}")),
                new Guarded("search clients", "clients.read",
                        MockMvcRequestBuilders.get("/api/v1/clients")),
                new Guarded("deactivate a client", "clients.update",
                        MockMvcRequestBuilders.post("/api/v1/clients/{id}/deactivate",
                                UUID.randomUUID())),
                new Guarded("register an employee", "staff.create",
                        MockMvcRequestBuilders.post("/api/v1/staff")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"firstName\":\"C\",\"lastName\":\"M\",\"positionId\":\""
                                        + UUID.randomUUID() + "\"}")),
                new Guarded("read employees", "staff.read",
                        MockMvcRequestBuilders.get("/api/v1/staff")),
                new Guarded("create a job title", "positions.write",
                        MockMvcRequestBuilders.post("/api/v1/positions")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"name\":\"Entrenador\"}")),
                new Guarded("read job titles", "positions.read",
                        MockMvcRequestBuilders.get("/api/v1/positions")),
                new Guarded("define a person field", "user_fields.write",
                        MockMvcRequestBuilders.post("/api/v1/person-fields")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"name\":\"x\",\"label\":\"X\",\"type\":\"TEXT\"}")),
                new Guarded("read person fields", "user_fields.read",
                        MockMvcRequestBuilders.get("/api/v1/person-fields")),
                new Guarded("read a person", "users.read",
                        MockMvcRequestBuilders.get("/api/v1/people/{id}", UUID.randomUUID())),
                new Guarded("deactivate a person", "users.update",
                        MockMvcRequestBuilders.post("/api/v1/people/{id}/deactivate",
                                UUID.randomUUID())));
    }

    @Test
    @DisplayName("every operation is refused for a token carrying no permissions")
    void noPermissionsIsRefused() throws Exception {
        for (Guarded operation : operations()) {
            MvcResult result = mockMvc.perform(operation.request()
                    .header("Authorization", "Bearer " + TestTokens.withoutPermissions(tenant)))
                    .andReturn();

            assertThat(result.getResponse().getStatus())
                    .as("%s must require %s", operation.name(), operation.permission())
                    .isEqualTo(403);
        }
    }

    @Test
    @DisplayName("a client session is refused on every staff operation, as unauthenticated (013 R-902)")
    void clientSessionIsRefused() throws Exception {
        for (Guarded operation : operations()) {
            MvcResult result = mockMvc.perform(operation.request()
                    .header("Authorization", "Bearer " + TestTokens.forClient(tenant, UUID.randomUUID())))
                    .andReturn();

            assertThat(result.getResponse().getStatus())
                    .as("%s must refuse a client session", operation.name())
                    .isEqualTo(401);
        }
    }

    @Test
    @DisplayName("an operator of Virtue is refused on every staff, client and service route (015 FR-023)")
    void operatorIsRefused() throws Exception {
        String operator = "Bearer " + TestTokens.forOperator(UUID.randomUUID());
        List<Guarded> routes = new ArrayList<>(operations());
        routes.add(new Guarded("a client's own profile", "", MockMvcRequestBuilders.get("/api/v1/me/profile")));
        routes.add(new Guarded("a service's read", "", MockMvcRequestBuilders.get("/internal/v1/clients")
                .header("X-Virtue-Tenant-Id", tenant)));

        for (Guarded route : routes) {
            MvcResult result = mockMvc.perform(route.request().header("Authorization", operator)).andReturn();

            assertThat(result.getResponse().getStatus())
                    .as("%s must refuse an operator", route.name())
                    .isEqualTo(401);
        }
    }

    @Test
    @DisplayName("a staff session is refused on a client's own routes (013 FR-024)")
    void staffSessionIsRefusedOnClientRoutes() throws Exception {
        MvcResult result = mockMvc.perform(MockMvcRequestBuilders.get("/api/v1/me/profile")
                        .header("Authorization", bearer("clients.read")))
                .andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(401);
    }

    @Test
    @DisplayName("every operation is refused for a token carrying the wrong permission")
    void theWrongPermissionIsRefused() throws Exception {
        for (Guarded operation : operations()) {
            MvcResult result = mockMvc.perform(operation.request()
                    .header("Authorization", bearer("some.other.permission")))
                    .andReturn();

            assertThat(result.getResponse().getStatus())
                    .as("%s must require exactly %s", operation.name(), operation.permission())
                    .isEqualTo(403);
        }
    }

    @Test
    @DisplayName("the right permission gets past the check")
    void theRightPermissionIsAccepted() throws Exception {
        // The control case. Without it, a service that refused everything would
        // pass both tests above.
        MvcResult result = mockMvc.perform(MockMvcRequestBuilders.get("/api/v1/clients")
                        .header("Authorization", bearer("clients.read")))
                .andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    @DisplayName("the bulk move needs both permissions when the selection spans both kinds")
    void bulkMoveNeedsBothPermissions() throws Exception {
        String body = "{\"targetBranchId\":\"" + FakeOrganization.active()
                + "\",\"clientIds\":[\"" + UUID.randomUUID()
                + "\"],\"staffIds\":[\"" + UUID.randomUUID() + "\"]}";

        MvcResult clientsOnly = mockMvc.perform(
                        MockMvcRequestBuilders.post("/api/v1/people/main-branch/move")
                                .header("Authorization", bearer("clients.update"))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body))
                .andReturn();

        // Moving employees is an employee operation, whichever endpoint does it.
        assertThat(clientsOnly.getResponse().getStatus()).isEqualTo(403);
    }

    @Test
    @DisplayName("a request with no token at all is refused before any permission is considered")
    void noTokenIsRefused() throws Exception {
        MvcResult result = mockMvc.perform(MockMvcRequestBuilders.get("/api/v1/clients"))
                .andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(401);
    }

    private String bearer(String... permissions) {
        return "Bearer " + TestTokens.forStaff(tenant, UUID.randomUUID(), permissions);
    }

    private record Guarded(String name, String permission, MockHttpServletRequestBuilder request) {
    }
}
