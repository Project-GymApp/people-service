package com.virtue.people.contract;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.virtue.people.support.FakeOrganization;
import com.virtue.people.support.FakeOrganization.Gym;
import com.virtue.people.support.RegistrationTestBase;
import com.virtue.people.support.TestTokens;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;

class PublicSurfaceTest extends RegistrationTestBase {

    @Test
    @DisplayName("the form is what the gym requires and the version of the text, with nothing kept")
    void asksOnlyWhatTheGymRequires() throws Exception {
        Gym gym = FakeOrganization.gym();
        assertThat(read(form(gym))).isEqualTo(Map.of("fields", List.of(), "privacyVersion", VERSION));
        MockHttpServletResponse response = form(gym);
        assertThat(response.getHeader("Set-Cookie")).isNull();
        assertThat(response.getHeader("Cache-Control")).isEqualTo("no-store");
    }

    @Test
    @DisplayName("a page that is off and a code nobody has are one answer; Organization down is another")
    void passesOnThatThereIsNoPage() throws Exception {
        Gym off = FakeOrganization.gym();
        FakeOrganization.turnPageOff(off);
        Gym nobody = new Gym(UUID.randomUUID(), "nobody", "", "", null);
        for (Gym gym : List.of(off, nobody)) {
            MockHttpServletResponse response = form(gym);
            assertThat(response.getStatus()).isEqualTo(404);
            assertThat(read(response)).containsEntry("type", "https://virtue.app/errors/page-not-found")
                    .containsEntry("detail", "There is no page at this address.");
            assertThat(send(gym, laura(newEmail())).getStatus()).isEqualTo(404);
        }
        FakeOrganization.stop();
        try {
            assertThat(form(off).getStatus()).isEqualTo(503);
        } finally {
            FakeOrganization.restart();
        }
    }

    @Test
    @DisplayName("a source past its hour is told when to come back, reading or sending")
    void limitsTheSource() throws Exception {
        String source = "203.0.113.7";
        for (int i = 0; i < 600; i++) {
            assertThat(ask(get("/public/v1/gyms/a_b/registration"), source).getStatus()).isEqualTo(404);
        }
        for (var request : List.of(get("/public/v1/gyms/a_b/registration"), post("/public/v1/registrations/correction"))) {
            MockHttpServletResponse refused = ask(request, source);
            assertThat(refused.getStatus()).isEqualTo(429);
            assertThat(Integer.parseInt(refused.getHeader("Retry-After"))).isBetween(3000, 3600);
        }
        assertThat(ask(get("/public/v1/gyms/a_b/registration"), "203.0.113.8").getStatus()).isEqualTo(404);
    }

    @Test
    @DisplayName("nothing else is public, and a session changes nothing")
    void nothingElse() throws Exception {
        Gym gym = FakeOrganization.gym();
        assertThat(ask(get("/public/v1/gyms/{slug}/registrations", gym.slug()), newSource()).getStatus()).isIn(401, 403);
        assertThat(ask(delete("/public/v1/gyms/{slug}/registration", gym.slug()), newSource()).getStatus()).isIn(401, 403);
        assertThat(ask(get("/public/v1/clients"), newSource()).getStatus()).isIn(401, 403);
        assertThat(ask(get("/public/v1/gyms/{slug}/registration", gym.slug())
                .header("Authorization", "Bearer " + TestTokens.forStaff(UUID.randomUUID(), UUID.randomUUID())), newSource())
                .getStatus()).isEqualTo(200);
    }
}
