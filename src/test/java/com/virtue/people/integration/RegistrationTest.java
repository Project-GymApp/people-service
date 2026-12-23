package com.virtue.people.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.virtue.people.support.FakeOrganization;
import com.virtue.people.support.FakeOrganization.Gym;
import com.virtue.people.support.RegistrationTestBase;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;

class RegistrationTest extends RegistrationTestBase {

    private void field(Gym gym, String name, String type, boolean required, List<String> options) throws Exception {
        assertThat(asStaff(gym, post("/api/v1/person-fields").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(options == null
                        ? Map.of("name", name, "label", name.toUpperCase(), "type", type, "required", required, "visible", true, "editable", true)
                        : Map.of("name", name, "label", name.toUpperCase(), "type", type, "required", required, "visible", true, "editable", true, "options", options))),
                "user_fields.write").getStatus()).isEqualTo(201);
    }

    private int waiting(Gym gym) throws Exception {
        return count("SELECT count(*) FROM registrations WHERE tenant_id = ? AND state = 'PENDING'", gym.tenantId());
    }

    @Test
    @DisplayName("sending creates nobody: one row waits a day and one message carries the link")
    void nothingIsCreatedBeforeConfirming() throws Exception {
        Gym gym = FakeOrganization.gym();
        String email = newEmail();
        MockHttpServletResponse response = send(gym, laura(email));
        assertThat(response.getStatus()).isEqualTo(202);
        assertThat(read(response)).containsOnlyKeys("correction", "expiresAt");
        assertThat(clientsOf(gym)).isZero();
        assertThat(count("SELECT count(*) FROM users WHERE tenant_id = ?", gym.tenantId())).isZero();
        assertThat(waiting(gym)).isEqualTo(1);
        List<Map<String, Object>> messages = messagesTo(email);
        assertThat(messages).hasSize(1);
        assertThat(messages.getFirst()).containsEntry("type", "REGISTRATION_CONFIRMATION")
                .containsEntry("variables", Map.of("gymName", gym.name(), "gymSlug", gym.slug(), "firstName", "Laura"))
                .containsEntry("capabilityExpiresAt", read(response).get("expiresAt"));
        assertThat(count("SELECT count(*) FROM outbox WHERE tenant_id = ? AND kind = 'DELIVERY' "
                + "AND expires_at BETWEEN now() + interval '1439 minutes' AND now() + interval '1441 minutes'", gym.tenantId()))
                .isEqualTo(1);
    }

    @Test
    @DisplayName("everything missing is named at once, the gym's own fields too")
    void namesEveryMissingField() throws Exception {
        Gym gym = FakeOrganization.gym();
        field(gym, "eps", "TEXT", true, null);
        field(gym, "sangre", "SINGLE_CHOICE", true, List.of("O+", "A+"));
        field(gym, "apodo", "TEXT", false, null);
        MockHttpServletResponse response = send(gym, Map.of("fields", Map.of("sangre", "Z")));
        assertThat(response.getStatus()).isEqualTo(400);
        assertThat((List<?>) read(response).get("errors")).hasToString("[birthDate: is required, "
                + "documentNumber: is required, documentType: must be one of CC, CE, PA, TI, email: is required, "
                + "fields.eps: is required, fields.sangre: must be one of: O+, A+, firstName: is required, "
                + "lastName: is required, phone: is required, privacyAccepted: must be accepted]");
        assertThat(((List<?>) read(form(gym)).get("fields"))).hasToString("[{name=eps, label=EPS, type=TEXT, options=null}, "
                + "{name=sangre, label=SANGRE, type=SINGLE_CHOICE, options=[O+, A+]}]");

        String email = newEmail();
        assertThat(send(gym, with(laura(email), "fields", Map.of("eps", "Sura", "sangre", "O+", "apodo", "x")))
                .getStatus()).isEqualTo(202);
        field(gym, "talla", "TEXT", true, null);
        Map<String, Object> confirmed = read(confirm(gym.tenantId(), linkSentTo(email)));
        assertThat(client(gym, (String) confirmed.get("clientId")).get("customFields"))
                .as("what was accepted stays valid when the gym asks for more")
                .isEqualTo(Map.of("eps", "Sura", "sangre", "O+"));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "firstName      | Visita evil.com",
        "firstName      | http://evil",
        "firstName      | 12345",
        "lastName       | <b>x</b>",
        "documentNumber | 1; DROP",
        "documentType   | DNI",
        "birthDate      | 12/04/1995",
        "birthDate      | 1850-01-01",
        "birthDate      | 2999-01-01",
        "email          | a@b",
        "email          | a@b.co, c@d.co",
        "phone          | 12",
        "phone          | llámame"})
    @DisplayName("what is not what it says is refused by name")
    void refusesNonsense(String name, String value) throws Exception {
        MockHttpServletResponse response = send(FakeOrganization.gym(), with(laura(newEmail()), name, value));
        assertThat(response.getStatus()).isEqualTo(400);
        assertThat((List<?>) read(response).get("errors")).hasSize(1).first().asString().startsWith(name + ": ");
    }

    @ParameterizedTest
    @ValueSource(strings = {"José María", "Ana M. de la O", "O'Neill", "Núñez-Peña", "D’Angelo", "Zoë"})
    @DisplayName("the names people have are accepted")
    void acceptsNames(String name) throws Exception {
        assertThat(send(FakeOrganization.gym(), with(laura(newEmail()), "lastName", name)).getStatus()).isEqualTo(202);
    }

    @ParameterizedTest
    @ValueSource(strings = {"Pacific/Kiritimati", "Pacific/Pago_Pago"})
    @DisplayName("eighteen is counted on the gym's date; a day less keeps nothing")
    void onlyAdults(String timezone) throws Exception {
        Gym gym = FakeOrganization.gym(timezone);
        LocalDate eighteenToday = LocalDate.now(ZoneId.of(timezone)).minusYears(18);
        String email = newEmail();
        MockHttpServletResponse young = send(gym, with(laura(email), "birthDate", eighteenToday.plusDays(1).toString()));
        assertThat(young.getStatus()).isEqualTo(422);
        assertThat(read(young)).containsEntry("type", "https://virtue.app/errors/under-age");
        assertThat(waiting(gym)).isZero();
        assertThat(count("SELECT count(*) FROM registration_messages WHERE tenant_id = ?", gym.tenantId())).isZero();
        assertThat(messagesTo(email)).isEmpty();
        assertThat(send(gym, with(laura(email), "birthDate", eighteenToday.toString())).getStatus()).isEqualTo(202);
    }

    @Test
    @DisplayName("another version of the text is refused; which is accepted, and when, stays with the client")
    void acceptsOneText() throws Exception {
        Gym gym = FakeOrganization.gym();
        String email = newEmail();
        MockHttpServletResponse stale = send(gym, with(laura(email), "privacyVersion", "2020-01"));
        assertThat(stale.getStatus()).isEqualTo(422);
        assertThat(read(stale)).containsEntry("type", "https://virtue.app/errors/privacy-version-stale");
        assertThat(waiting(gym)).isZero();
        send(gym, laura(email));
        String clientId = (String) read(confirm(gym.tenantId(), linkSentTo(email))).get("clientId");
        assertThat(count("SELECT count(*) FROM clients WHERE id = ? AND registered_by = 'SELF' AND privacy_version = ? "
                + "AND privacy_accepted_at > now() - interval '1 minute'", UUID.fromString(clientId), VERSION)).isEqualTo(1);
    }

    @Test
    @DisplayName("the plan and the branch are hints: a branch that is not active is dropped, nonsense too")
    void hintsNeverRefuse() throws Exception {
        Gym gym = FakeOrganization.gym();
        String plan = UUID.randomUUID().toString();
        String email = newEmail();
        send(gym, with(with(laura(email), "planId", plan), "branchId", gym.branchId().toString()));
        assertThat(read(confirm(gym.tenantId(), linkSentTo(email)))).containsEntry("planId", plan)
                .containsEntry("branchId", gym.branchId().toString());

        String other = newEmail();
        assertThat(send(gym, with(with(laura(other), "planId", "x"), "branchId", UUID.randomUUID().toString())).getStatus())
                .isEqualTo(202);
        assertThat(read(confirm(gym.tenantId(), linkSentTo(other)))).containsEntry("planId", null)
                .containsEntry("branchId", null);
    }

    @Test
    @DisplayName("sending again for an address leaves one waiting, with the last link")
    void sendingAgainReplaces() throws Exception {
        Gym gym = FakeOrganization.gym();
        String email = newEmail();
        String first = (String) read(send(gym, laura(email))).get("correction");
        String firstLink = linkSentTo(email);
        send(gym, with(laura(email.toUpperCase()), "firstName", "Sofía"));
        assertThat(waiting(gym)).isEqualTo(1);
        assertThat(resolve(gym.tenantId(), firstLink).getStatus()).isEqualTo(404);
        assertThat(correct(first, null).getStatus()).isEqualTo(410);
        assertThat(read(resolve(gym.tenantId(), linkSentTo(email)))).containsEntry("firstName", "Sofía");
    }

    @Test
    @DisplayName("the browser that sent it corrects the address or asks again; the earlier link dies and the day does not grow")
    void correcting() throws Exception {
        Gym gym = FakeOrganization.gym();
        String wrong = newEmail();
        String right = newEmail();
        Map<String, Object> sent = read(send(gym, laura(wrong)));
        String correction = (String) sent.get("correction");
        String wrongLink = linkSentTo(wrong);

        MockHttpServletResponse corrected = correct(correction, right);
        assertThat(corrected.getStatus()).isEqualTo(202);
        assertThat(read(corrected)).isEqualTo(Map.of("expiresAt", sent.get("expiresAt")));
        assertThat(resolve(gym.tenantId(), wrongLink).getStatus()).isEqualTo(404);
        String firstLink = linkSentTo(right);

        assertThat(correct(correction, null).getStatus()).isEqualTo(202);
        assertThat(messagesTo(right)).hasSize(2);
        assertThat(resolve(gym.tenantId(), firstLink).getStatus()).isEqualTo(404);
        assertThat(read(resolve(gym.tenantId(), linkSentTo(right)))).containsEntry("email", right);
        assertThat(waiting(gym)).isEqualTo(1);
        assertThat(correct(correction, "not an address").getStatus()).isEqualTo(400);

        confirm(gym.tenantId(), linkSentTo(right));
        MockHttpServletResponse closed = correct(correction, null);
        assertThat(closed.getStatus()).isEqualTo(410);
        assertThat(read(closed)).containsEntry("type", "https://virtue.app/errors/correction-closed");
        for (String nonsense : List.of("", "x", "****", correction.substring(4))) {
            assertThat(correct(nonsense, null).getStatus()).isEqualTo(410);
        }
    }

    @Test
    @DisplayName("correcting to an address that already waits leaves one waiting for it")
    void correctingToOneThatWaits() throws Exception {
        Gym gym = FakeOrganization.gym();
        String taken = newEmail();
        send(gym, laura(taken));
        String correction = (String) read(send(gym, with(laura(newEmail()), "firstName", "Pedro"))).get("correction");
        assertThat(correct(correction, taken).getStatus()).isEqualTo(202);
        assertThat(waiting(gym)).isEqualTo(1);
        assertThat(read(resolve(gym.tenantId(), linkSentTo(taken)))).containsEntry("firstName", "Pedro");
    }
}
