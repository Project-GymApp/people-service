package com.virtue.people.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.virtue.people.support.FakeOrganization;
import com.virtue.people.support.FakeOrganization.Gym;
import com.virtue.people.support.RegistrationTestBase;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class RegistrationKnownEmailTest extends RegistrationTestBase {

    private final Gym gym = FakeOrganization.gym();
    private final String email = newEmail();

    private String person() throws Exception {
        return text("SELECT u::text FROM users u WHERE tenant_id = ? AND lower(email) = lower(?)", gym.tenantId(), email);
    }

    private String profile() throws Exception {
        return text("SELECT c::text FROM clients c WHERE tenant_id = ?", gym.tenantId());
    }

    private Map<String, Object> lastMessage() throws Exception {
        return messagesTo(email).getLast();
    }

    @Test
    @DisplayName("an active client is told they already are one, keeps their record, and the link gives that record")
    void activeClient() throws Exception {
        UUID clientId = registerAtTheDesk(gym, email, newDocument());
        String person = person();
        String profile = profile();
        assertThat(send(gym, laura(email.toUpperCase())).getStatus()).isEqualTo(202);
        assertThat(messagesTo(email).getLast()).containsEntry("type", "REGISTRATION_ALREADY_CLIENT").containsKey("capability");
        String link = linkSentTo(email);
        assertThat(read(resolve(gym.tenantId(), link))).containsEntry("person", "CLIENT").containsEntry("firstName", "Marta")
                .containsEntry("lastName", "Ríos").containsEntry("email", email);
        assertThat(read(confirm(gym.tenantId(), link))).containsEntry("clientId", clientId.toString());
        assertThat(person()).isEqualTo(person);
        assertThat(profile()).isEqualTo(profile);
        assertThat(clientsOf(gym)).isEqualTo(1);
    }

    @Test
    @DisplayName("an inactive client, or an inactive person, is sent to the gym without a link")
    void inactive() throws Exception {
        registerAtTheDesk(gym, email, null);
        for (String table : List.of("clients", "users")) {
            run("UPDATE clients SET status = 'INACTIVE' WHERE tenant_id = ?", gym.tenantId());
            run("UPDATE users SET status = ? WHERE tenant_id = ?", table.equals("users") ? "INACTIVE" : "ACTIVE", gym.tenantId());
            assertThat(send(gym, laura(email)).getStatus()).isEqualTo(202);
            assertThat(lastMessage()).containsEntry("type", "REGISTRATION_CONTACT_GYM")
                    .doesNotContainKeys("capability", "capabilityExpiresAt");
        }
    }

    @Test
    @DisplayName("staff without a client profile gain one: nothing of their record changes")
    void staffWithoutProfile() throws Exception {
        run("INSERT INTO users (id, tenant_id, first_name, last_name, email, status, created_at, updated_at) "
                + "VALUES (gen_random_uuid(), ?, 'Sofía', 'León', ?, 'ACTIVE', now(), now())", gym.tenantId(), email);
        String person = person();
        send(gym, laura(email));
        assertThat(lastMessage()).containsEntry("type", "REGISTRATION_CONFIRMATION");
        String link = linkSentTo(email);
        assertThat(read(resolve(gym.tenantId(), link))).containsEntry("person", "STAFF").containsEntry("firstName", "Sofía");
        Map<String, Object> confirmed = read(confirm(gym.tenantId(), link));
        assertThat(person()).isEqualTo(person);
        assertThat(client(gym, (String) confirmed.get("clientId"))).containsEntry("firstName", "Sofía")
                .containsEntry("documentNumber", null).containsEntry("registeredBy", "SELF").containsEntry("documentMatch", null);
    }

    @Test
    @DisplayName("someone the desk registered between sending and confirming is found again")
    void registeredMeanwhile() throws Exception {
        send(gym, laura(email));
        String link = linkSentTo(email);
        UUID clientId = registerAtTheDesk(gym, email, null);
        String person = person();
        assertThat(read(resolve(gym.tenantId(), link))).containsEntry("person", "CLIENT");
        assertThat(read(confirm(gym.tenantId(), link))).containsEntry("clientId", clientId.toString());
        assertThat(person()).isEqualTo(person);
        assertThat(clientsOf(gym)).isEqualTo(1);
    }

    @Test
    @DisplayName("someone deactivated between sending and confirming is not registered")
    void deactivatedMeanwhile() throws Exception {
        registerAtTheDesk(gym, email, null);
        send(gym, laura(email));
        String link = linkSentTo(email);
        run("UPDATE clients SET status = 'INACTIVE' WHERE tenant_id = ?", gym.tenantId());
        assertThat(resolve(gym.tenantId(), link).getStatus()).isEqualTo(404);
        assertThat(confirm(gym.tenantId(), link).getStatus()).isEqualTo(404);
    }
}
