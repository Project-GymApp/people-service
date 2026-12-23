package com.virtue.people.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.virtue.people.support.FakeOrganization;
import com.virtue.people.support.FakeOrganization.Gym;
import com.virtue.people.support.RegistrationTestBase;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;

class RegistrationLimitsTest extends RegistrationTestBase {

    private static void refused(MockHttpServletResponse response) {
        assertThat(response.getStatus()).isEqualTo(429);
        assertThat(Integer.parseInt(response.getHeader("Retry-After"))).isBetween(1, 3600);
    }

    @Test
    @DisplayName("a group registers from one place; past sixty messages an hour that place waits")
    void perSource() throws Exception {
        String source = newSource();
        Gym gym = FakeOrganization.gym();
        for (int i = 0; i < 31; i++) {
            assertThat(send(gym, laura(newEmail()), source).getStatus()).isEqualTo(202);
        }
        Gym another = FakeOrganization.gym();
        for (int i = 31; i < 60; i++) {
            assertThat(send(another, laura(newEmail()), source).getStatus()).isEqualTo(202);
        }
        refused(send(another, laura(newEmail()), source));
        assertThat(send(another, laura(newEmail())).getStatus()).isEqualTo(202);
        assertThat(count("SELECT count(*) FROM registration_messages WHERE source_hash LIKE '%203%' AND source_hash LIKE '%.%'"))
                .as("no address in clear").isZero();
    }

    @Test
    @DisplayName("an address gets five messages an hour, corrections counted, whoever asks and whatever the gym")
    void perAddress() throws Exception {
        String email = newEmail();
        String correction = null;
        for (int i = 0; i < 3; i++) {
            correction = (String) read(send(FakeOrganization.gym(), laura(email))).get("correction");
        }
        assertThat(correct(correction, null).getStatus()).isEqualTo(202);
        assertThat(correct(correction, null).getStatus()).isEqualTo(202);
        refused(correct(correction, null));
        refused(send(FakeOrganization.gym(), laura(email.toUpperCase())));
        assertThat(messagesTo(email)).hasSize(5);
        run("UPDATE registration_messages SET created_at = created_at - interval '1 hour' WHERE email_hash IN "
                + "(SELECT email_hash FROM registration_messages GROUP BY email_hash HAVING count(*) = 5)");
        assertThat(correct(correction, null).getStatus()).as("an hour later").isEqualTo(202);
    }

    @Test
    @DisplayName("a gym takes three hundred an hour")
    void perGym() throws Exception {
        Gym gym = FakeOrganization.gym();
        run("INSERT INTO registration_messages (id, source_hash, email_hash, tenant_id, created_at) "
                + "SELECT gen_random_uuid(), md5(n::text), md5(n::text), ?, now() - interval '10 minutes' "
                + "FROM generate_series(1, 299) n", gym.tenantId());
        assertThat(send(gym, laura(newEmail())).getStatus()).isEqualTo(202);
        MockHttpServletResponse response = send(gym, laura(newEmail()));
        refused(response);
        assertThat(Integer.parseInt(response.getHeader("Retry-After"))).isBetween(2900, 3001);
        assertThat(send(FakeOrganization.gym(), laura(newEmail())).getStatus()).isEqualTo(202);
    }

    @Test
    @DisplayName("neither the tables without isolation nor the message that waits hold anybody in clear")
    void keepsNobodyInClear() throws Exception {
        Gym gym = FakeOrganization.gym();
        String email = newEmail();
        Map<String, Object> body = laura(email);
        send(gym, body);
        UUID tenant = gym.tenantId();
        for (String table : new String[] {"registration_messages", "registration_schedule", "outbox"}) {
            for (String secret : new String[] {email, (String) body.get("documentNumber"), linkSentTo(email)}) {
                assertThat(count("SELECT count(*) FROM " + table + " t WHERE t.tenant_id = ? AND t::text LIKE ?",
                        tenant, "%" + secret + "%")).as(table).isZero();
            }
        }
        assertThat(count("SELECT count(*) FROM registrations t WHERE t.tenant_id = ? AND t::text LIKE ?",
                tenant, "%" + linkSentTo(email) + "%")).as("the link is kept as its fingerprint").isZero();
    }
}
