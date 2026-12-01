package com.virtue.people.isolation;

import static org.assertj.core.api.Assertions.assertThat;

import com.virtue.people.domain.person.OwnerProvisioningService;
import com.virtue.people.domain.person.OwnerProvisioningService.OwnerDetails;
import com.virtue.people.domain.person.OwnerProvisioningService.ProvisionedOwner;
import com.virtue.people.security.InternalTenantFilter;
import com.virtue.people.security.TenantContext;
import com.virtue.people.support.FakeOrganization;
import com.virtue.people.support.IntegrationTestBase;
import com.virtue.people.support.TestTokens;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import tools.jackson.databind.ObjectMapper;

/**
 * Spec SC-001: authenticated as gym A, attempt every operation this service
 * offers against gym B's identifiers, and require every attempt to fail.
 *
 * <h2>It grows with the surface</h2>
 * Each story phase appends its own operations to {@link #operations()} as they
 * are built — clients in US2, employees and job titles in US3, the remaining
 * internal contracts in US5, the bulk move in US8. Auditing isolation once at
 * the end would mean finding a leak after everything already depends on the
 * shape that caused it.
 *
 * <h2>Why 404 and never 403</h2>
 * A {@code 403} tells the caller the record exists and belongs to someone else,
 * which is itself the cross-tenant disclosure spec FR-063 forbids. Under
 * row-level security the application usually cannot tell the difference either:
 * the row is simply not there, which is the mechanism working as intended.
 */
class CrossTenantSuite extends IntegrationTestBase {

    private static UUID gymA;
    private static UUID gymB;
    private static ProvisionedOwner ownerOfB;
    private static UUID clientOfB;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private OwnerProvisioningService provisioning;

    @BeforeEach
    void seedTwoGymsWithOwners() throws Exception {
        if (ownerOfB != null) {
            return;
        }
        gymA = UUID.randomUUID();
        gymB = UUID.randomUUID();
        provisioning.provisionOwner(gymA, owner("ana"));
        ownerOfB = provisioning.provisionOwner(gymB, owner("bruno"));
        TenantContext.clear();

        clientOfB = registerClientIn(gymB);
    }

    private UUID registerClientIn(UUID tenantId) throws Exception {
        String body = """
                {"documentType":"CC","documentNumber":"%s","firstName":"Carla","lastName":"Diaz",
                 "email":"carla-%s@example.com"}
                """.formatted("DOC-" + UUID.randomUUID(), UUID.randomUUID());

        MvcResult created = mockMvc.perform(MockMvcRequestBuilders.post("/api/v1/clients")
                        .header("Authorization", tokenFor(tenantId, "clients.create"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andReturn();

        assertThat(created.getResponse().getStatus()).isEqualTo(201);
        return UUID.fromString(new ObjectMapper()
                .readValue(created.getResponse().getContentAsString(), java.util.Map.class)
                .get("clientId").toString());
    }

    private String tokenFor(UUID tenantId, String... permissions) {
        return "Bearer " + TestTokens.forStaff(tenantId, UUID.randomUUID(), permissions);
    }

    /**
     * Every operation that names a record, paired with an identifier belonging
     * to the other gym. One entry per operation the service exposes.
     */
    private List<Attempt> operations() {
        List<Attempt> attempts = new ArrayList<>();

        // Contract C4, asked about gym B's employee while naming gym A.
        attempts.add(new Attempt("C4 confirm employee active",
                MockMvcRequestBuilders.get("/internal/v1/staff/{id}/active", ownerOfB.staffId())
                        .header("Authorization", TestTokens.serviceBearer())
                        .header(InternalTenantFilter.TENANT_HEADER, gymA.toString())));

        // US2: every client operation, against gym B's client while holding a
        // session for gym A.
        attempts.add(new Attempt("read a client",
                MockMvcRequestBuilders.get("/api/v1/clients/{id}", clientOfB)
                        .header("Authorization", tokenFor(gymA, "clients.read"))));
        attempts.add(new Attempt("update a client",
                MockMvcRequestBuilders.patch("/api/v1/clients/{id}", clientOfB)
                        .header("Authorization", tokenFor(gymA, "clients.update"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"+57 300 999 9999\"}")));
        attempts.add(new Attempt("deactivate a client",
                MockMvcRequestBuilders.post("/api/v1/clients/{id}/deactivate", clientOfB)
                        .header("Authorization", tokenFor(gymA, "clients.update"))));
        attempts.add(new Attempt("activate a client",
                MockMvcRequestBuilders.post("/api/v1/clients/{id}/activate", clientOfB)
                        .header("Authorization", tokenFor(gymA, "clients.update"))));
        attempts.add(new Attempt("assign a client's main branch",
                MockMvcRequestBuilders.put("/api/v1/clients/{id}/main-branch", clientOfB)
                        .header("Authorization", tokenFor(gymA, "clients.update"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"branchId\":\"" + FakeOrganization.active() + "\"}")));

        // US3: employees and job titles.
        attempts.add(new Attempt("read an employee",
                MockMvcRequestBuilders.get("/api/v1/staff/{id}", ownerOfB.staffId())
                        .header("Authorization", tokenFor(gymA, "staff.read"))));
        attempts.add(new Attempt("deactivate an employee",
                MockMvcRequestBuilders.post("/api/v1/staff/{id}/deactivate", ownerOfB.staffId())
                        .header("Authorization", tokenFor(gymA, "staff.update"))));
        attempts.add(new Attempt("read a job title",
                MockMvcRequestBuilders.get("/api/v1/positions/{id}", ownerOfB.positionId())
                        .header("Authorization", tokenFor(gymA, "positions.read"))));
        attempts.add(new Attempt("deactivate a job title",
                MockMvcRequestBuilders.post("/api/v1/positions/{id}/deactivate",
                                ownerOfB.positionId())
                        .header("Authorization", tokenFor(gymA, "positions.write"))));
        attempts.add(new Attempt("read a person",
                MockMvcRequestBuilders.get("/api/v1/people/{id}", ownerOfB.userId())
                        .header("Authorization", tokenFor(gymA, "users.read"))));
        attempts.add(new Attempt("deactivate a person",
                MockMvcRequestBuilders.post("/api/v1/people/{id}/deactivate", ownerOfB.userId())
                        .header("Authorization", tokenFor(gymA, "users.update"))));

        // US5: the remaining internal contracts, asked with gym A's tenant about
        // gym B's records.
        attempts.add(new Attempt("C2 client summary",
                MockMvcRequestBuilders.get("/internal/v1/clients/{id}/summary", clientOfB)
                        .header("Authorization", TestTokens.serviceBearer())
                        .header(InternalTenantFilter.TENANT_HEADER, gymA.toString())));
        attempts.add(new Attempt("C2 employee summary",
                MockMvcRequestBuilders.get("/internal/v1/staff/{id}/summary", ownerOfB.staffId())
                        .header("Authorization", TestTokens.serviceBearer())
                        .header(InternalTenantFilter.TENANT_HEADER, gymA.toString())));

        // US8: the branch filter and the bulk move, aimed at gym B's people.
        attempts.add(new Attempt("move another gym's client",
                MockMvcRequestBuilders.post("/api/v1/people/main-branch/move")
                        .header("Authorization", tokenFor(gymA, "clients.update", "staff.update"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"targetBranchId\":\"" + FakeOrganization.active()
                                + "\",\"clientIds\":[\"" + clientOfB + "\"]}")));

        // US6: the gym's own fields.
        attempts.add(new Attempt("deactivate another gym's field",
                MockMvcRequestBuilders.post("/api/v1/person-fields/{id}/deactivate",
                                UUID.randomUUID())
                        .header("Authorization", tokenFor(gymA, "user_fields.write"))));

        return attempts;
    }

    @Test
    @DisplayName("every operation refuses another gym's identifier, with 404 and never 403")
    void everyOperationIsScopedToItsOwnGym() throws Exception {
        for (Attempt attempt : operations()) {
            MvcResult result = mockMvc.perform(attempt.request()).andReturn();

            assertThat(result.getResponse().getStatus())
                    .as("%s must not reach another gym's record", attempt.name())
                    .isEqualTo(404);
        }
    }

    @Test
    @DisplayName("the same operation succeeds for the gym that owns the record")
    void theControlCase() throws Exception {
        // Without this, a suite of 404s would pass just as well against a
        // service that answers 404 to everything.
        MvcResult result = mockMvc.perform(
                        MockMvcRequestBuilders.get("/internal/v1/staff/{id}/active",
                                        ownerOfB.staffId())
                                .header("Authorization", TestTokens.serviceBearer())
                        .header(InternalTenantFilter.TENANT_HEADER, gymB.toString()))
                .andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(result.getResponse().getContentAsString()).contains("\"active\":true");
    }

    private OwnerDetails owner(String who) {
        return new OwnerDetails("CC", "DOC-" + UUID.randomUUID(), who, "Ruiz", null, null,
                who + "-" + UUID.randomUUID() + "@example.com", null, "Administrador");
    }

    private record Attempt(String name, MockHttpServletRequestBuilder request) {
    }
}
