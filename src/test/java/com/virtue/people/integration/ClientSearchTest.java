package com.virtue.people.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.virtue.people.support.FakeOrganization;
import com.virtue.people.support.IntegrationTestBase;
import com.virtue.people.support.TestTokens;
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
import tools.jackson.databind.ObjectMapper;

/**
 * Finding a member again — by name at the front desk, by document when they have
 * forgotten which email they used, by branch when a location closes.
 *
 * <p>Always bounded: an unbounded list over a gym's whole membership is both a
 * denial-of-service surface and a bulk personal-data surface (spec FR-013,
 * Assumption 9).
 */
class ClientSearchTest extends IntegrationTestBase {

    private static final UUID TENANT = UUID.randomUUID();
    private static final UUID OTHER_GYM = UUID.randomUUID();

    private static boolean seeded;
    private static UUID branch;
    private static String anaDocument;
    private static String anaEmail;

    private final ObjectMapper json = new ObjectMapper();

    @Autowired
    private MockMvc mockMvc;

    @BeforeEach
    void seedAGym() throws Exception {
        if (seeded) {
            return;
        }
        branch = FakeOrganization.active();
        anaDocument = "DOC-" + UUID.randomUUID();
        anaEmail = "ana-" + UUID.randomUUID() + "@example.com";

        register(TENANT, "Ana", "Ruiz", anaEmail, anaDocument, branch);
        register(TENANT, "Andres", "Gomez", "andres-" + UUID.randomUUID() + "@example.com",
                "DOC-" + UUID.randomUUID(), branch);
        register(TENANT, "Beatriz", "Lopez", "bea-" + UUID.randomUUID() + "@example.com",
                "DOC-" + UUID.randomUUID(), null);
        register(OTHER_GYM, "Ana", "Ruiz", "other-" + UUID.randomUUID() + "@example.com",
                "DOC-" + UUID.randomUUID(), null);
        seeded = true;
    }

    @Test
    @DisplayName("a partial name finds the people it starts")
    void findsByPartialName() throws Exception {
        List<Map<String, Object>> found = search("q=An");

        assertThat(found).hasSize(2);
        assertThat(found).allSatisfy(client ->
                assertThat((String) client.get("displayName")).startsWith("An"));
    }

    @Test
    @DisplayName("name matching ignores case")
    void nameMatchingIgnoresCase() throws Exception {
        assertThat(search("q=ana")).hasSize(1);
        assertThat(search("q=ANA")).hasSize(1);
    }

    @Test
    @DisplayName("an exact document or email finds exactly one person")
    void findsByDocumentAndEmail() throws Exception {
        assertThat(search("document=" + anaDocument)).hasSize(1);
        assertThat(search("email=" + anaEmail)).hasSize(1);
        assertThat(search("email=" + anaEmail.toUpperCase())).hasSize(1);
    }

    @Test
    @DisplayName("filtering by branch answers clarification C1's question")
    void findsByBranch() throws Exception {
        List<Map<String, Object>> onBranch = search("branchId=" + branch);

        assertThat(onBranch).hasSize(2);
        assertThat(onBranch).allSatisfy(client ->
                assertThat(client.get("mainBranchId")).isEqualTo(branch.toString()));
    }

    @Test
    @DisplayName("a search never reaches another gym's members")
    void neverCrossesIntoAnotherGym() throws Exception {
        List<Map<String, Object>> found = search("q=Ana");

        // Both gyms have an Ana Ruiz. This one sees one of them.
        assertThat(found).hasSize(1);
        assertThat(found.getFirst().get("email")).isEqualTo(anaEmail);
    }

    @Test
    @DisplayName("results are paged, and the cursor walks the whole gym exactly once")
    void pagesWithoutRepeatingOrSkipping() throws Exception {
        MvcResult first = perform("limit=2");
        Map<String, Object> firstPage = json.readValue(
                first.getResponse().getContentAsString(), Map.class);
        List<Map<String, Object>> firstItems = (List<Map<String, Object>>) firstPage.get("items");

        assertThat(firstItems).hasSize(2);
        assertThat(firstPage.get("nextCursor")).isNotNull();

        Map<String, Object> secondPage = json.readValue(
                perform("limit=2&cursor=" + firstPage.get("nextCursor"))
                        .getResponse().getContentAsString(), Map.class);
        List<Map<String, Object>> secondItems = (List<Map<String, Object>>) secondPage.get("items");

        assertThat(secondItems).isNotEmpty();
        assertThat(secondItems).noneSatisfy(item ->
                assertThat(firstItems).contains(item));
    }

    @Test
    @DisplayName("a page size above the maximum is refused rather than truncated")
    void oversizedPageIsRefused() throws Exception {
        MvcResult result = perform("limit=5000");

        // Silently returning 200 rows for a request for 5000 hides the limit and
        // makes the caller think it has everything.
        assertThat(result.getResponse().getStatus()).isEqualTo(400);
    }

    @Test
    @DisplayName("a list row carries what identifies someone, not their whole record")
    void listRowsAreNarrow() throws Exception {
        Map<String, Object> row = search("q=Ana").getFirst();

        assertThat(row.keySet()).containsExactlyInAnyOrder(
                "clientId", "userId", "displayName", "documentNumber", "email", "phone",
                "status", "mainBranchId");
        // A screen showing hundreds of people at once has no business carrying
        // addresses, emergency contacts or observations.
        assertThat(row).doesNotContainKeys("address", "notes", "emergencyContactName");
    }

    private List<Map<String, Object>> search(String query) throws Exception {
        Map<String, Object> page = json.readValue(
                perform(query).getResponse().getContentAsString(), Map.class);
        return (List<Map<String, Object>>) page.get("items");
    }

    private MvcResult perform(String query) throws Exception {
        return mockMvc.perform(get("/api/v1/clients?" + query)
                        .header("Authorization", bearer(TENANT, "clients.read")))
                .andReturn();
    }

    private void register(UUID tenantId, String firstName, String lastName, String email,
            String document, UUID branchId) throws Exception {
        String body = """
                {"documentType":"CC","documentNumber":"%s","firstName":"%s","lastName":"%s",
                 "email":"%s","phone":"+57 300 000 0000"%s}
                """.formatted(document, firstName, lastName, email,
                branchId == null ? "" : ",\"mainBranchId\":\"" + branchId + "\"");

        MvcResult result = mockMvc.perform(post("/api/v1/clients")
                        .header("Authorization", bearer(tenantId, "clients.create"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
    }

    private String bearer(UUID tenantId, String... permissions) {
        return "Bearer " + TestTokens.forStaff(tenantId, UUID.randomUUID(), permissions);
    }
}
