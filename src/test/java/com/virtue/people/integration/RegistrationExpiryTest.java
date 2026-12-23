package com.virtue.people.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.virtue.people.domain.registration.RegistrationEraser;
import com.virtue.people.support.FakeOrganization;
import com.virtue.people.support.FakeOrganization.Gym;
import com.virtue.people.support.RegistrationTestBase;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class RegistrationExpiryTest extends RegistrationTestBase {

    @Autowired
    private RegistrationEraser eraser;

    private static void expire(Gym gym) throws Exception {
        run("UPDATE registrations SET expires_at = now() WHERE tenant_id = ?", gym.tenantId());
        run("UPDATE registration_schedule SET expires_at = now() WHERE tenant_id = ?", gym.tenantId());
    }

    @Test
    @DisplayName("once it expires nothing of the person is left, whichever gym it was, and what waits elsewhere stays")
    void erasesWhatExpired() throws Exception {
        List<Gym> gyms = new ArrayList<>();
        List<String> links = new ArrayList<>();
        List<String> corrections = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            Gym gym = FakeOrganization.gym();
            String email = newEmail();
            corrections.add((String) read(send(gym, laura(email))).get("correction"));
            links.add(linkSentTo(email));
            expire(gym);
            gyms.add(gym);
        }
        Gym waiting = FakeOrganization.gym();
        send(waiting, laura(newEmail()));

        for (int i = 0; i < 3; i++) {
            assertThat(resolve(gyms.get(i).tenantId(), links.get(i)).getStatus()).as("expired before it is erased").isEqualTo(404);
            assertThat(confirm(gyms.get(i).tenantId(), links.get(i)).getStatus()).isEqualTo(404);
            assertThat(correct(corrections.get(i), null).getStatus()).isEqualTo(410);
        }
        eraser.erase();
        for (Gym gym : gyms) {
            assertThat(count("SELECT count(*) FROM registrations WHERE tenant_id = ?", gym.tenantId())).isZero();
            assertThat(count("SELECT count(*) FROM registration_schedule WHERE tenant_id = ?", gym.tenantId())).isZero();
            assertThat(clientsOf(gym)).isZero();
        }
        assertThat(count("SELECT count(*) FROM registrations WHERE tenant_id = ?", waiting.tenantId())).isEqualTo(1);
    }

    @Test
    @DisplayName("confirming empties the personal columns at once, and the row goes with its day")
    void confirmingEmpties() throws Exception {
        Gym gym = FakeOrganization.gym();
        String email = newEmail();
        send(gym, laura(email));
        assertThat(confirm(gym.tenantId(), linkSentTo(email)).getStatus()).isEqualTo(200);
        assertThat(count("SELECT num_nonnulls(email, first_name, last_name, document_type, document_number, birth_date, "
                + "phone, fields, correction_hash) FROM registrations WHERE tenant_id = ?", gym.tenantId())).isZero();
        expire(gym);
        eraser.erase();
        assertThat(count("SELECT count(*) FROM registrations WHERE tenant_id = ?", gym.tenantId())).isZero();
        assertThat(clientsOf(gym)).as("the client stays").isEqualTo(1);
    }

    @Test
    @DisplayName("what was counted is forgotten after a day")
    void forgetsMessages() throws Exception {
        Gym gym = FakeOrganization.gym();
        send(gym, laura(newEmail()));
        send(gym, laura(newEmail()));
        run("UPDATE registration_messages SET created_at = now() - interval '25 hours' WHERE id IN "
                + "(SELECT id FROM registration_messages WHERE tenant_id = ? LIMIT 1)", gym.tenantId());
        eraser.erase();
        assertThat(count("SELECT count(*) FROM registration_messages WHERE tenant_id = ?", gym.tenantId())).isEqualTo(1);
    }
}
