package com.virtue.people.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.virtue.people.support.IntegrationTestBase;
import com.virtue.people.support.TestTokens;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

class DuplicateRegistrationTest extends IntegrationTestBase {

    private static final UUID GYM_A = UUID.randomUUID();
    private static final UUID GYM_B = UUID.randomUUID();

    @Autowired
    private MockMvc mockMvc;

    @Test
    @DisplayName("the same email twice in one gym is refused")
    void duplicateEmailIsRefused() throws Exception {
        String email = newEmail();

        assertThat(register(GYM_A, email, newDocument()).getResponse().getStatus()).isEqualTo(201);

        MvcResult second = register(GYM_A, email, newDocument());
        assertThat(second.getResponse().getStatus()).isEqualTo(409);
        assertThat(second.getResponse().getContentAsString()).contains("this gym");
    }

    @Test
    @DisplayName("the same document twice in one gym is refused")
    void duplicateDocumentIsRefused() throws Exception {
        String document = newDocument();

        assertThat(register(GYM_A, newEmail(), document).getResponse().getStatus()).isEqualTo(201);

        MvcResult second = register(GYM_A, newEmail(), document);
        assertThat(second.getResponse().getStatus()).isEqualTo(409);
    }

    @Test
    @DisplayName("the refusal names no identifier and nothing outside this gym")
    void refusalDisclosesNothing() throws Exception {
        String email = newEmail();
        String document = newDocument();
        MvcResult first = register(GYM_A, email, document);
        String createdClientId = first.getResponse().getContentAsString();

        MvcResult second = register(GYM_A, email, newDocument());
        String body = second.getResponse().getContentAsString();

        assertThat(body).doesNotContain(email);
        assertThat(body).doesNotContain(document);
        assertThat(createdClientId).isNotBlank();
        assertThat(body).doesNotContain(createdClientId.replaceAll(".*\"clientId\":\"([^\"]+)\".*", "$1"));
    }

    @Test
    @DisplayName("two gyms register the same person independently")
    void theSamePersonInTwoGymsIsTwoRecords() throws Exception {
        String email = newEmail();
        String document = newDocument();

        MvcResult inA = register(GYM_A, email, document);
        MvcResult inB = register(GYM_B, email, document);

        assertThat(inA.getResponse().getStatus()).isEqualTo(201);
        assertThat(inB.getResponse().getStatus())
                .as("gym B knows nothing of gym A's member")
                .isEqualTo(201);
        assertThat(inA.getResponse().getContentAsString())
                .isNotEqualTo(inB.getResponse().getContentAsString());
    }

    @Test
    @DisplayName("email matching ignores case, so one person cannot become two")
    void emailIsMatchedWithoutCase() throws Exception {
        String email = newEmail();

        assertThat(register(GYM_A, email, newDocument()).getResponse().getStatus()).isEqualTo(201);

        MvcResult upper = register(GYM_A, email.toUpperCase(), newDocument());
        assertThat(upper.getResponse().getStatus()).isEqualTo(409);
    }

    @Test
    @DisplayName("an existing person registered again as a client is told plainly")
    void alreadyAClientIsRefusedClearly() throws Exception {
        String email = newEmail();
        String document = newDocument();

        register(GYM_A, email, document);
        MvcResult again = register(GYM_A, email, document);

        assertThat(again.getResponse().getStatus()).isEqualTo(409);
        assertThat(again.getResponse().getContentAsString()).contains("already");
    }

    private MvcResult register(UUID tenantId, String email, String document) throws Exception {
        String body = """
                {"documentType":"CC","documentNumber":"%s","firstName":"Maria","lastName":"Ruiz",
                 "email":"%s"}
                """.formatted(document, email);

        return mockMvc.perform(post("/api/v1/clients")
                        .header("Authorization", "Bearer "
                                + TestTokens.forStaff(tenantId, UUID.randomUUID(), "clients.create"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andReturn();
    }

    private String newEmail() {
        return "dup-" + UUID.randomUUID() + "@example.com";
    }

    private String newDocument() {
        return "DOC-" + UUID.randomUUID();
    }
}
