package com.virtue.people.contract;

import static org.assertj.core.api.Assertions.assertThat;

import com.virtue.people.domain.person.OwnerProvisioningService;
import com.virtue.people.domain.person.OwnerProvisioningService.OwnerDetails;
import com.virtue.people.domain.person.OwnerProvisioningService.ProvisionedOwner;
import com.virtue.people.security.InternalTenantFilter;
import com.virtue.people.security.TenantContext;
import com.virtue.people.support.IntegrationTestBase;
import com.virtue.people.support.TestTokens;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import tools.jackson.databind.ObjectMapper;

/**
 * Contract C4, exercised as its consumers call it.
 *
 * <p>Organization calls this during provisioning, before it will record a tenant
 * owner; Auth calls it before creating a credential. Neither can present a
 * session token — provisioning happens before any staff session for the tenant
 * exists — so the tenant travels in a header, and a request without it is
 * refused rather than answered from the identifier alone (research R-006).
 */
class StaffActiveContractTest extends IntegrationTestBase {

    private static UUID tenantId;
    private static ProvisionedOwner owner;

    private final ObjectMapper json = new ObjectMapper();

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private OwnerProvisioningService provisioning;

    @BeforeEach
    void seedAnEmployee() {
        if (owner != null) {
            return;
        }
        tenantId = UUID.randomUUID();
        owner = provisioning.provisionOwner(tenantId, new OwnerDetails("CC",
                "DOC-" + UUID.randomUUID(), "Ana", "Ruiz", null, null,
                "c4-" + UUID.randomUUID() + "@northgym.com", null, "Administrador"));
        TenantContext.clear();
    }

    @Test
    @DisplayName("answers with exactly the fields organization-service deserialises")
    void answersTheAgreedShape() throws Exception {
        MvcResult result = confirm(owner.staffId(), tenantId.toString());

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        Map<String, Object> body =
                json.readValue(result.getResponse().getContentAsString(), Map.class);

        // StaffSummary in organization-service is a record of exactly these
        // three components; anything more or less breaks its deserialisation.
        assertThat(body.keySet()).isEqualTo(Set.of("staffId", "userId", "active"));
        assertThat(body.get("staffId")).isEqualTo(owner.staffId().toString());
        assertThat(body.get("userId")).isEqualTo(owner.userId().toString());
        assertThat(body.get("active")).isEqualTo(true);
    }

    @Test
    @DisplayName("carries no personal data beyond the identifiers it was asked about")
    void carriesNoPersonalData() throws Exception {
        String body = confirm(owner.staffId(), tenantId.toString())
                .getResponse().getContentAsString();

        assertThat(body)
                .doesNotContain("Ana", "Ruiz", "northgym.com", "DOC-", "Administrador");
    }

    @Test
    @DisplayName("a request without the tenant header is refused, never guessed")
    void tenantHeaderIsRequired() throws Exception {
        MvcResult result = mockMvc.perform(MockMvcRequestBuilders
                        .get("/internal/v1/staff/{id}/active", owner.staffId())
                        .header("Authorization", TestTokens.serviceBearer()))
                .andReturn();

        // Defaulting here would be the unscoped read with extra steps.
        assertThat(result.getResponse().getStatus()).isEqualTo(400);
    }

    @Test
    @DisplayName("a malformed tenant header is refused")
    void malformedTenantHeaderIsRefused() throws Exception {
        MvcResult result = confirm(owner.staffId(), "not-a-tenant");

        assertThat(result.getResponse().getStatus()).isEqualTo(400);
    }

    @Test
    @DisplayName("another gym's employee is answered as not found, never 403")
    void anotherGymsEmployeeIsNotFound() throws Exception {
        MvcResult result = confirm(owner.staffId(), UUID.randomUUID().toString());

        // 403 would confirm the identifier is real and belongs to someone else,
        // which is itself the disclosure FR-063 forbids.
        assertThat(result.getResponse().getStatus()).isEqualTo(404);
    }

    @Test
    @DisplayName("an unknown employee is answered the same way as a foreign one")
    void unknownEmployeeIsIndistinguishable() throws Exception {
        MvcResult unknown = confirm(UUID.randomUUID(), tenantId.toString());
        MvcResult foreign = confirm(owner.staffId(), UUID.randomUUID().toString());

        assertThat(unknown.getResponse().getStatus())
                .isEqualTo(foreign.getResponse().getStatus());
    }

    private MvcResult confirm(UUID staffId, String tenantHeader) throws Exception {
        return mockMvc.perform(MockMvcRequestBuilders
                        .get("/internal/v1/staff/{id}/active", staffId)
                        .header("Authorization", TestTokens.serviceBearer())
                        .header(InternalTenantFilter.TENANT_HEADER, tenantHeader))
                .andReturn();
    }
}
