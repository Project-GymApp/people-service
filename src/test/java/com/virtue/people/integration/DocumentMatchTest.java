package com.virtue.people.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;

import com.virtue.people.support.FakeOrganization;
import com.virtue.people.support.FakeOrganization.Gym;
import com.virtue.people.support.RegistrationTestBase;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;

class DocumentMatchTest extends RegistrationTestBase {

    private final Gym gym = FakeOrganization.gym();

    private String registerWith(String document) throws Exception {
        String email = newEmail();
        send(gym, with(laura(email), "documentNumber", document));
        return (String) read(confirm(gym.tenantId(), linkSentTo(email))).get("clientId");
    }

    private MockHttpServletResponse setDocument(String clientId, String document, String... permissions) throws Exception {
        return asStaff(gym, patch("/api/v1/clients/{id}", clientId).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("documentType", "CC", "documentNumber", document))), permissions);
    }

    @Test
    @DisplayName("a document someone else holds does not stop the registration; staff see whose it is until one is set")
    void pointsAtWhoHoldsIt() throws Exception {
        String document = newDocument();
        UUID holder = registerAtTheDesk(gym, newEmail(), document);
        String clientId = registerWith(document);
        Map<String, Object> record = client(gym, clientId);
        assertThat(record).containsEntry("documentNumber", null).containsEntry("documentType", null)
                .containsEntry("firstName", "Laura").containsEntry("registeredBy", "SELF");
        assertThat(record.get("documentMatch")).asInstanceOf(org.assertj.core.api.InstanceOfAssertFactories.MAP)
                .containsEntry("clientId", holder.toString()).containsEntry("staffId", null)
                .containsEntry("displayName", "Marta Ríos").containsKey("userId");
        assertThat(client(gym, holder.toString())).containsEntry("documentMatch", null).containsEntry("registeredBy", "STAFF");

        MockHttpServletResponse withoutReading = setDocument(clientId, document, "clients.update");
        assertThat(withoutReading.getStatus()).as("still held").isEqualTo(409);
        run("UPDATE clients SET notes = 'x' WHERE id = ?", UUID.fromString(clientId));
        assertThat(setDocument(clientId, newDocument(), "clients.update").getStatus()).isEqualTo(200);
        assertThat(client(gym, clientId)).containsEntry("documentMatch", null);
    }

    @Test
    @DisplayName("whoever may change clients but not read them is not told whose document it is")
    void onlyToWhoReadsClients() throws Exception {
        String document = newDocument();
        registerAtTheDesk(gym, newEmail(), document);
        String clientId = registerWith(document);
        MockHttpServletResponse answer = asStaff(gym, patch("/api/v1/clients/{id}", clientId)
                .contentType(MediaType.APPLICATION_JSON).content("{\"notes\":\"x\"}"), "clients.update");
        assertThat(read(answer)).containsEntry("documentMatch", null).containsEntry("clientId", clientId);
    }

    @Test
    @DisplayName("two confirming the same document at once both get in, and one of them points at the other")
    void twoAtOnce() throws Exception {
        String document = newDocument();
        String one = newEmail();
        String other = newEmail();
        send(gym, with(laura(one), "documentNumber", document));
        send(gym, with(laura(other), "documentNumber", document));
        List<String> links = List.of(linkSentTo(one), linkSentTo(other));
        try (ExecutorService together = Executors.newFixedThreadPool(2)) {
            List<Future<MockHttpServletResponse>> calls = links.stream()
                    .map(link -> together.submit(() -> confirm(gym.tenantId(), link))).toList();
            for (Future<MockHttpServletResponse> call : calls) {
                assertThat(call.get().getStatus()).isEqualTo(200);
            }
        }
        assertThat(count("SELECT count(*) FROM users WHERE tenant_id = ? AND document_number = ?", gym.tenantId(), document))
                .isEqualTo(1);
        assertThat(count("SELECT count(*) FROM clients c JOIN clients h ON h.user_id = c.document_match_user_id "
                + "WHERE c.tenant_id = ? AND h.id <> c.id", gym.tenantId())).isEqualTo(1);
    }
}
