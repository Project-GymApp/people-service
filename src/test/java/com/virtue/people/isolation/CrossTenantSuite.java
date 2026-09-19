package com.virtue.people.isolation;

import static org.assertj.core.api.Assertions.assertThat;

import com.virtue.people.domain.person.OwnerProvisioningService;
import com.virtue.people.domain.person.OwnerProvisioningService.OwnerDetails;
import com.virtue.people.domain.person.OwnerProvisioningService.ProvisionedOwner;
import com.virtue.people.security.InternalTenantFilter;
import com.virtue.people.security.TenantContext;
import com.virtue.people.support.IntegrationTestBase;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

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

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private OwnerProvisioningService provisioning;

    @BeforeEach
    void seedTwoGymsWithOwners() {
        if (ownerOfB != null) {
            return;
        }
        gymA = UUID.randomUUID();
        gymB = UUID.randomUUID();
        provisioning.provisionOwner(gymA, owner("ana"));
        ownerOfB = provisioning.provisionOwner(gymB, owner("bruno"));
        TenantContext.clear();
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
                        .header(InternalTenantFilter.TENANT_HEADER, gymA.toString())));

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
