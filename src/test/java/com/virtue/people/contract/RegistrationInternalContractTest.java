package com.virtue.people.contract;

import static org.assertj.core.api.Assertions.assertThat;

import com.virtue.people.support.FakeOrganization;
import com.virtue.people.support.FakeOrganization.Gym;
import com.virtue.people.support.RegistrationTestBase;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;

class RegistrationInternalContractTest extends RegistrationTestBase {

    @Test
    @DisplayName("C39 says whom the link would register and changes nothing, however often it is opened")
    void resolves() throws Exception {
        Gym gym = FakeOrganization.gym();
        String email = newEmail();
        send(gym, laura(email));
        String link = linkSentTo(email);
        for (int i = 0; i < 3; i++) {
            Map<String, Object> opened = read(resolve(gym.tenantId(), link));
            assertThat(opened).hasSize(5).containsEntry("person", "NEW").containsEntry("userId", null)
                    .containsEntry("firstName", "Laura").containsEntry("lastName", "Gómez").containsEntry("email", email);
        }
        assertThat(clientsOf(gym)).isZero();
        assertThat(resolve(FakeOrganization.gym().tenantId(), link).getStatus()).as("another gym").isEqualTo(404);
        assertThat(resolve(gym.tenantId(), link + "x").getStatus()).isEqualTo(404);
        assertThat(resolve(gym.tenantId(), " ").getStatus()).isEqualTo(400);
    }

    @Test
    @DisplayName("C40 creates one client, twenty at once create one, and it answers the same for fifteen minutes")
    void confirmsOnce() throws Exception {
        Gym gym = FakeOrganization.gym();
        String email = newEmail();
        Map<String, Object> body = laura(email);
        send(gym, body);
        String link = linkSentTo(email);
        assertThat(confirm(FakeOrganization.gym().tenantId(), link).getStatus()).as("another gym").isEqualTo(404);

        Set<String> answers = new HashSet<>();
        try (ExecutorService together = Executors.newFixedThreadPool(20)) {
            List<Future<MockHttpServletResponse>> calls = new ArrayList<>();
            for (int i = 0; i < 20; i++) {
                calls.add(together.submit(() -> confirm(gym.tenantId(), link)));
            }
            for (Future<MockHttpServletResponse> call : calls) {
                assertThat(call.get().getStatus()).isEqualTo(200);
                answers.add(call.get().getContentAsString());
            }
        }
        assertThat(answers).hasSize(1);
        assertThat(clientsOf(gym)).isEqualTo(1);
        Map<String, Object> confirmed = read(confirm(gym.tenantId(), link));
        assertThat(confirmed).containsOnlyKeys("userId", "clientId", "email", "planId", "branchId").containsEntry("email", email);
        assertThat(client(gym, (String) confirmed.get("clientId"))).containsEntry("firstName", "Laura")
                .containsEntry("documentNumber", body.get("documentNumber")).containsEntry("birthDate", "1995-04-12")
                .containsEntry("phone", "+57 300 123 4567").containsEntry("status", "ACTIVE");
        assertThat(count("SELECT count(*) FROM outbox WHERE event_type = 'people.client.registered' AND tenant_id = ? "
                + "AND payload->>'actorType' = 'CLIENT' AND payload->'payload'->>'registeredBy' = 'SELF' "
                + "AND payload->'payload'->>'clientId' = ?", gym.tenantId(), confirmed.get("clientId"))).isEqualTo(1);
        assertThat(resolve(gym.tenantId(), link).getStatus()).as("used").isEqualTo(404);

        run("UPDATE registrations SET confirmed_at = now() - interval '15 minutes' WHERE tenant_id = ?", gym.tenantId());
        assertThat(confirm(gym.tenantId(), link).getStatus()).isEqualTo(404);
        assertThat(clientsOf(gym)).isEqualTo(1);
    }

    @Test
    @DisplayName("a client the gym deactivated within those minutes is not given back")
    void deactivatedMeanwhile() throws Exception {
        Gym gym = FakeOrganization.gym();
        String email = newEmail();
        send(gym, laura(email));
        String link = linkSentTo(email);
        String clientId = (String) read(confirm(gym.tenantId(), link)).get("clientId");
        run("UPDATE clients SET status = 'INACTIVE' WHERE id = ?", UUID.fromString(clientId));
        assertThat(confirm(gym.tenantId(), link).getStatus()).isEqualTo(404);
    }
}
