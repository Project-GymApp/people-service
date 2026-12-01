package com.virtue.people.contract;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.virtue.people.domain.person.OwnerProvisioningService;
import com.virtue.people.domain.person.OwnerProvisioningService.OwnerDetails;
import com.virtue.people.domain.person.OwnerProvisioningService.ProvisionedOwner;
import com.virtue.people.events.OutboxRecord;
import com.virtue.people.events.OutboxRepository;
import com.virtue.people.security.InternalTenantFilter;
import com.virtue.people.security.TenantContext;
import com.virtue.people.support.IntegrationTestBase;
import com.virtue.people.support.TestTokens;
import java.io.InputStream;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;
import org.yaml.snakeyaml.Yaml;
import tools.jackson.databind.ObjectMapper;

/**
 * Personal data must not leave this service through a contract or an event
 * (spec FR-046, FR-080, FR-093, SC-011).
 *
 * <p>The person in this test is given deliberately distinctive values — an
 * address, an emergency contact, an observation — so that any of them appearing
 * anywhere is unmistakable. The leak this guards against is not malice; it is
 * somebody serialising an entity because it was convenient, and a field added
 * two years later riding along.
 */
class ContractResponseLeakTest extends IntegrationTestBase {

    private static final String ADDRESS = "Calle Secreta 42";
    private static final String EMERGENCY_CONTACT = "Contacto De Emergencia";
    private static final String NOTES = "Observacion Privada";

    private static UUID tenantId;
    private static ProvisionedOwner owner;
    private static UUID clientId;
    private static String document;

    private final ObjectMapper json = new ObjectMapper();

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private OwnerProvisioningService provisioning;

    @Autowired
    private OutboxRepository outbox;

    @Autowired
    private TransactionTemplate transactions;

    @BeforeEach
    void seedAPersonWithEverything() throws Exception {
        if (owner != null) {
            return;
        }
        tenantId = UUID.randomUUID();
        document = "DOC-" + UUID.randomUUID();
        owner = provisioning.provisionOwner(tenantId, new OwnerDetails("CC",
                "DOC-" + UUID.randomUUID(), "Ana", "Ruiz", null, null,
                "leak-owner-" + UUID.randomUUID() + "@northgym.com", null, "Administrador"));
        TenantContext.clear();

        MvcResult created = mockMvc.perform(post("/api/v1/clients")
                        .header("Authorization", bearer("clients.create"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"documentType":"CC","documentNumber":"%s","firstName":"Carla",
                                 "lastName":"Diaz","email":"leak-%s@example.com",
                                 "phone":"+57 300 123 4567","address":"%s","city":"Bogota",
                                 "emergencyContactName":"%s","emergencyContactPhone":"+57 300 765 4321",
                                 "notes":"%s"}
                                """.formatted(document, UUID.randomUUID(), ADDRESS,
                                EMERGENCY_CONTACT, NOTES))).andReturn();
        clientId = UUID.fromString((String) json.readValue(
                created.getResponse().getContentAsString(), Map.class).get("clientId"));
    }

    @Test
    @DisplayName("no internal contract response carries personal detail")
    void contractsCarryNoPersonalDetail() throws Exception {
        List<String> responses = List.of(
                internal(get("/internal/v1/clients/{id}/summary", clientId)),
                internal(get("/internal/v1/staff/{id}/summary", owner.staffId())),
                internal(get("/internal/v1/staff/{id}/active", owner.staffId())),
                internal(post("/internal/v1/people/summaries")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"clientIds\":[\"" + clientId + "\"]}")));

        assertThat(responses).allSatisfy(body -> assertThat(body)
                .doesNotContain(ADDRESS)
                .doesNotContain(EMERGENCY_CONTACT)
                .doesNotContain(NOTES)
                .doesNotContain(document)
                .doesNotContain("Bogota")
                .doesNotContain("+57 300 123 4567"));
    }

    @Test
    @DisplayName("no event payload carries personal detail")
    void eventsCarryNoPersonalDetail() {
        List<String> payloads = transactions.execute(status -> outbox.findAll().stream()
                .map(OutboxRecord::getPayload)
                .toList());

        assertThat(payloads).isNotEmpty();
        assertThat(payloads).allSatisfy(payload -> assertThat(payload)
                .doesNotContain(ADDRESS)
                .doesNotContain(EMERGENCY_CONTACT)
                .doesNotContain(NOTES)
                .doesNotContain(document));
    }

    @Test
    @DisplayName("the published contract declares only the narrow summary fields")
    void publishedContractMatchesWhatIsServed() throws Exception {
        Map<String, Object> declared = schemaProperties("PersonSummary");

        Map<String, Object> served = json.readValue(
                internal(get("/internal/v1/clients/{id}/summary", clientId)), Map.class);

        // The document is the contract, so it must not promise more than the
        // service returns, nor allow less.
        assertThat(declared.keySet()).containsAll(served.keySet());
        assertThat(declared.keySet()).doesNotContain(
                "email", "phone", "address", "documentNumber", "notes");
    }

    private String internal(
            org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request)
            throws Exception {
        MvcResult result = mockMvc.perform(request
                .header("Authorization", TestTokens.serviceBearer())
                        .header(InternalTenantFilter.TENANT_HEADER, tenantId.toString())).andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        return result.getResponse().getContentAsString();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> schemaProperties(String schemaName) {
        try (InputStream yaml = getClass().getResourceAsStream("/openapi/internal-v1.yaml")) {
            Map<String, Object> contract = (Map<String, Object>) new Yaml().load(yaml);
            Map<String, Object> components = (Map<String, Object>) contract.get("components");
            Map<String, Object> schemas = (Map<String, Object>) components.get("schemas");
            Map<String, Object> schema = (Map<String, Object>) schemas.get(schemaName);
            return (Map<String, Object>) schema.get("properties");
        } catch (Exception e) {
            throw new IllegalStateException("The internal contract is missing from the build", e);
        }
    }

    private String bearer(String... permissions) {
        return "Bearer " + TestTokens.forStaff(tenantId, UUID.randomUUID(), permissions);
    }
}
