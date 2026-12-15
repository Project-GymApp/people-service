package com.virtue.people.contract;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.virtue.people.domain.person.OwnerProvisioningService;
import com.virtue.people.domain.person.OwnerProvisioningService.OwnerDetails;
import com.virtue.people.domain.person.OwnerProvisioningService.ProvisionedOwner;
import com.virtue.people.security.InternalTenantFilter;
import com.virtue.people.security.TenantContext;
import com.virtue.people.support.IntegrationTestBase;
import com.virtue.people.support.TestTokens;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.ObjectMapper;

/**
 * Login resolution and the person summaries, exercised as their consumers will call them.
 *
 * <p>These are what make Auth, Membership and Billing, and Reporting buildable.
 * Each is read-only, private-network only, and names its tenant explicitly
 * because none of its callers has a session to forward.
 */
class InternalContractTest extends IntegrationTestBase {

    private static UUID tenantId;
    private static ProvisionedOwner owner;
    private static UUID clientId;
    private static String ownerEmail;

    private final ObjectMapper json = new ObjectMapper();

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private OwnerProvisioningService provisioning;

    @BeforeEach
    void seedAGym() throws Exception {
        if (owner != null) {
            return;
        }
        tenantId = UUID.randomUUID();
        ownerEmail = "owner-" + UUID.randomUUID() + "@northgym.com";
        owner = provisioning.provisionOwner(tenantId, new OwnerDetails("CC",
                "DOC-" + UUID.randomUUID(), "Ana", "Ruiz", null, null, ownerEmail, null,
                "Administrador"));
        TenantContext.clear();

        MvcResult created = mockMvc.perform(post("/api/v1/clients")
                        .header("Authorization", "Bearer " + TestTokens.forStaff(
                                tenantId, UUID.randomUUID(), "clients.create"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"documentType":"CC","documentNumber":"%s","firstName":"Carla",
                                 "lastName":"Diaz","email":"carla-%s@example.com",
                                 "phone":"+57 300 000 0000","address":"Calle 1",
                                 "emergencyContactName":"Bruno","notes":"Prefers mornings"}
                                """.formatted("DOC-" + UUID.randomUUID(), UUID.randomUUID())))
                .andReturn();
        clientId = UUID.fromString((String) json.readValue(
                created.getResponse().getContentAsString(), Map.class).get("clientId"));
    }

    @Test
    @DisplayName("C1 resolves an employee's login identifier without touching a secret")
    void resolvesAnEmployee() throws Exception {
        Map<String, Object> identity = resolveLogin(tenantId, ownerEmail);

        assertThat(identity.get("found")).isEqualTo(true);
        assertThat(identity.get("userId")).isEqualTo(owner.userId().toString());
        assertThat(identity.get("staffId")).isEqualTo(owner.staffId().toString());
        assertThat(identity.get("staffStatus")).isEqualTo("ACTIVE");
        assertThat(identity.keySet())
                .containsExactlyInAnyOrder("found", "userId", "staffId", "staffStatus",
                        "clientId", "clientStatus");
        assertThat(identity.get("clientId")).isNull();
    }

    @Test
    @DisplayName("C1 answers a client-only person with no employee profile, so Auth refuses them")
    void clientOnlyPersonCannotSignIn() throws Exception {
        Map<String, Object> client = json.readValue(
                readClient(clientId).getResponse().getContentAsString(), Map.class);

        Map<String, Object> identity = resolveLogin(tenantId,
                emailOf(UUID.fromString((String) client.get("userId"))));

        assertThat(identity.get("found")).isEqualTo(true);
        // A null staffId and a client profile: Auth may let them in as a client only (013).
        assertThat(identity.get("staffId")).isNull();
        assertThat(identity.get("clientId")).isEqualTo(clientId.toString());
        assertThat(identity.get("clientStatus")).isEqualTo("ACTIVE");
    }

    @Test
    @DisplayName("C35 gives Auth a client's login address, display name and status")
    void clientLoginAddress() throws Exception {
        MvcResult res = mockMvc.perform(get("/internal/v1/clients/{id}/email", clientId)
                        .header("Authorization", TestTokens.serviceBearer())
                        .header(InternalTenantFilter.TENANT_HEADER, tenantId.toString()))
                .andReturn();

        assertThat(res.getResponse().getStatus()).isEqualTo(200);
        Map<String, Object> body = json.readValue(res.getResponse().getContentAsString(), Map.class);
        assertThat(body.keySet())
                .containsExactlyInAnyOrder("clientId", "userId", "email", "displayName", "status");
        assertThat(body.get("clientId")).isEqualTo(clientId.toString());
        assertThat((String) body.get("email")).startsWith("carla-");
        assertThat(body.get("displayName")).isEqualTo("Carla Diaz");
        assertThat(body.get("status")).isEqualTo("ACTIVE");
    }

    @Test
    @DisplayName("C35 answers 404 for another gym's client")
    void clientLoginAddressOtherGym() throws Exception {
        assertThat(mockMvc.perform(get("/internal/v1/clients/{id}/email", clientId)
                        .header("Authorization", TestTokens.serviceBearer())
                        .header(InternalTenantFilter.TENANT_HEADER, UUID.randomUUID().toString()))
                .andReturn().getResponse().getStatus()).isEqualTo(404);
    }

    @Test
    @DisplayName("C1 answers the same way for an identifier nobody holds")
    void unknownIdentifierIsIndistinguishable() throws Exception {
        MvcResult known = performResolve(tenantId, ownerEmail);
        MvcResult unknown = performResolve(tenantId, "nobody-" + UUID.randomUUID() + "@x.com");

        assertThat(unknown.getResponse().getStatus())
                .isEqualTo(known.getResponse().getStatus())
                .isEqualTo(200);
        Map<String, Object> answer =
                json.readValue(unknown.getResponse().getContentAsString(), Map.class);
        assertThat(answer.get("found")).isEqualTo(false);
        assertThat(answer.get("userId")).isNull();
    }

    @Test
    @DisplayName("C1 will not resolve an identifier belonging to another gym")
    void identifiersDoNotCrossGyms() throws Exception {
        Map<String, Object> identity = resolveLogin(UUID.randomUUID(), ownerEmail);

        assertThat(identity.get("found")).isEqualTo(false);
    }

    @Test
    @DisplayName("C2 carries identity and status, and no personal detail")
    void summariesAreNarrow() throws Exception {
        String client = internal(get("/internal/v1/clients/{id}/summary", clientId))
                .getResponse().getContentAsString();

        assertThat(client).contains("displayName", "ACTIVE");
        // Enrolling someone does not require their address or their notes.
        assertThat(client).doesNotContain("Calle 1", "Bruno", "Prefers mornings", "DOC-");
    }

    @Test
    @DisplayName("C2 gives an employee's job title, since that is what a manager screen shows")
    void staffSummaryCarriesTheJobTitle() throws Exception {
        Map<String, Object> summary = json.readValue(
                internal(get("/internal/v1/staff/{id}/summary", owner.staffId()))
                        .getResponse().getContentAsString(), Map.class);

        assertThat(summary.get("staffId")).isEqualTo(owner.staffId().toString());
        assertThat(summary.get("positionName")).isEqualTo("Administrador");
        assertThat(summary).doesNotContainKey("email");
    }

    @Test
    @DisplayName("C3 answers many at once and omits what it cannot see")
    void bulkSummariesOmitUnknownIdentifiers() throws Exception {
        String body = """
                {"clientIds":["%s","%s"],"staffIds":["%s"]}
                """.formatted(clientId, UUID.randomUUID(), owner.staffId());

        Map<String, Object> answer = json.readValue(internal(
                        post("/internal/v1/people/summaries")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body))
                .getResponse().getContentAsString(), Map.class);

        // A report naming a record this gym cannot see has a gap, not a failure.
        assertThat((List<?>) answer.get("clients")).hasSize(1);
        assertThat((List<?>) answer.get("staff")).hasSize(1);
    }

    @Test
    @DisplayName("C3 refuses more identifiers than the contract allows")
    void bulkSummariesAreCapped() throws Exception {
        String ids = IntStream.range(0, 501)
                .mapToObj(i -> "\"" + UUID.randomUUID() + "\"")
                .collect(java.util.stream.Collectors.joining(","));

        MvcResult result = internal(post("/internal/v1/people/summaries")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"clientIds\":[" + ids + "]}"));

        assertThat(result.getResponse().getStatus()).isEqualTo(422);
    }

    @Test
    @DisplayName("every summary call refuses a request with no tenant header")
    void tenantHeaderIsRequiredOnSummaries() throws Exception {
        MvcResult result = mockMvc.perform(
                        get("/internal/v1/clients/{id}/summary", clientId)
                                .header("Authorization", TestTokens.serviceBearer()))
                .andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(400);
    }

    private Map<String, Object> resolveLogin(UUID tenant, String email) throws Exception {
        return json.readValue(performResolve(tenant, email).getResponse().getContentAsString(),
                Map.class);
    }

    private MvcResult performResolve(UUID tenant, String email) throws Exception {
        return mockMvc.perform(post("/internal/v1/people/resolve-login")
                        .header("Authorization", TestTokens.serviceBearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tenantId\":\"" + tenant + "\",\"email\":\"" + email + "\"}"))
                .andReturn();
    }

    private MvcResult internal(
            org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request)
            throws Exception {
        return mockMvc.perform(request.header("Authorization", TestTokens.serviceBearer())
                        .header(InternalTenantFilter.TENANT_HEADER,
                tenantId.toString())).andReturn();
    }

    private MvcResult readClient(UUID clientIdentifier) throws Exception {
        return mockMvc.perform(
                        org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                                .get("/api/v1/clients/{id}", clientIdentifier)
                                .header("Authorization", "Bearer " + TestTokens.forStaff(
                                        tenantId, UUID.randomUUID(), "clients.read")))
                .andReturn();
    }

    private String emailOf(UUID userId) throws Exception {
        MvcResult result = mockMvc.perform(
                        org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                                .get("/api/v1/people/{id}", userId)
                                .header("Authorization", "Bearer " + TestTokens.forStaff(
                                        tenantId, UUID.randomUUID(), "users.read")))
                .andReturn();
        return (String) json.readValue(result.getResponse().getContentAsString(), Map.class)
                .get("email");
    }
}
