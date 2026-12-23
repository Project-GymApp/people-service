package com.virtue.people.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.virtue.people.support.FakeOrganization;
import com.virtue.people.support.FakeOrganization.Gym;
import com.virtue.people.support.RegistrationTestBase;
import com.virtue.people.support.TestTokens;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

class DocumentCheckTest extends RegistrationTestBase {

    private final Gym gym = FakeOrganization.gym();

    private static MockHttpServletRequestBuilder check(Object clientId) {
        return post("/api/v1/clients/{id}/document-check", clientId);
    }

    @Test
    @DisplayName("who checked it and when stay in the record, and the event names the staff")
    void whoAndWhen() throws Exception {
        UUID clientId = registerAtTheDesk(gym, newEmail(), newDocument());
        UUID staffId = UUID.randomUUID();
        assertThat(client(gym, clientId.toString())).containsEntry("documentCheckedAt", null)
                .containsEntry("documentCheckedByStaffId", null);
        assertThat(mockMvc.perform(check(clientId).header("Authorization",
                        "Bearer " + TestTokens.forStaff(gym.tenantId(), staffId, "clients.update")))
                .andReturn().getResponse().getStatus()).isEqualTo(204);
        assertThat(client(gym, clientId.toString())).containsEntry("documentCheckedByStaffId", staffId.toString())
                .hasEntrySatisfying("documentCheckedAt", at -> assertThat(at).isNotNull());
        assertThat(count("SELECT count(*) FROM outbox WHERE event_type = 'people.client.documentChecked' AND tenant_id = ? "
                        + "AND payload->>'actorStaffId' = ? AND payload->'payload' = jsonb_build_object('clientId', ?::text)",
                gym.tenantId(), staffId.toString(), clientId.toString())).isEqualTo(1);
    }

    @Test
    @DisplayName("without a document there is nothing to check; a match without one is dismissed")
    void nothingToCheck() throws Exception {
        UUID without = registerAtTheDesk(gym, newEmail(), null);
        MockHttpServletResponse refused = asStaff(gym, check(without), "clients.update");
        assertThat(refused.getStatus()).isEqualTo(409);
        assertThat(read(refused)).containsEntry("type", "https://virtue.app/errors/no-document");

        String document = newDocument();
        registerAtTheDesk(gym, newEmail(), document);
        String email = newEmail();
        send(gym, with(laura(email), "documentNumber", document));
        String clientId = (String) read(confirm(gym.tenantId(), linkSentTo(email))).get("clientId");
        assertThat(client(gym, clientId).get("documentMatch")).isNotNull();
        assertThat(asStaff(gym, check(clientId), "clients.update").getStatus()).isEqualTo(204);
        assertThat(client(gym, clientId)).containsEntry("documentMatch", null);
        assertThat(asStaff(gym, check(clientId), "clients.update").getStatus()).isEqualTo(409);
    }

    @Test
    @DisplayName("an old version, a client of another gym and staff who may not change clients are refused")
    void refusals() throws Exception {
        UUID clientId = registerAtTheDesk(gym, newEmail(), newDocument());
        String version = asStaff(gym, get("/api/v1/clients/{id}", clientId), "clients.read").getHeader("ETag");
        assertThat(asStaff(gym, check(clientId).header("If-Match", version), "clients.update").getStatus()).isEqualTo(204);
        assertThat(asStaff(gym, check(clientId).header("If-Match", version), "clients.update").getStatus()).isEqualTo(412);
        assertThat(asStaff(gym, check(clientId), "clients.read").getStatus()).isEqualTo(403);
        assertThat(asStaff(FakeOrganization.gym(), check(clientId), "clients.update").getStatus()).isEqualTo(404);
    }
}
