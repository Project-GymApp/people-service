package com.virtue.people.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.virtue.people.support.FakeOrganization;
import com.virtue.people.support.FakeOrganization.Gym;
import com.virtue.people.support.RegistrationTestBase;
import com.virtue.people.support.TestTokens;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

class LogPrivacyTest extends RegistrationTestBase {

    private static final String FIRST_NAME = "Nombredistintivo";
    private static final String LAST_NAME = "Apellidodistintivo";
    private static final String ADDRESS = "Direccion Muy Particular 99";
    private static final String NOTES = "Observacion Confidencial";

    private final UUID tenant = UUID.randomUUID();

    private ListAppender<ILoggingEvent> captured;

    @BeforeEach
    void captureLogs() {
        captured = new ListAppender<>();
        captured.start();
        ((Logger) LoggerFactory.getLogger("ROOT")).addAppender(captured);
    }

    @AfterEach
    void stopCapturing() {
        ((Logger) LoggerFactory.getLogger("ROOT")).detachAppender(captured);
    }

    @Test
    @DisplayName("no personal data appears in the log across the main flows")
    void personalDataNeverReachesTheLog() throws Exception {
        String email = "logprivacy-" + UUID.randomUUID() + "@example.com";
        String document = "DOC-" + UUID.randomUUID();

        UUID clientId = register(email, document);
        mockMvc.perform(get("/api/v1/clients?q=" + FIRST_NAME)
                .header("Authorization", bearer("clients.read"))).andReturn();
        mockMvc.perform(post("/api/v1/clients/{id}/deactivate", clientId)
                .header("Authorization", bearer("clients.update"))).andReturn();
        mockMvc.perform(get("/api/v1/clients/{id}", UUID.randomUUID())
                .header("Authorization", bearer("clients.read"))).andReturn();
        mockMvc.perform(post("/internal/v1/people/resolve-login")
                        .header("Authorization", TestTokens.serviceBearer())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"tenantId\":\"" + tenant + "\",\"email\":\"" + email + "\"}"))
                .andReturn();

        String logged = String.join("\n", messages());

        assertThat(logged).doesNotContain(FIRST_NAME);
        assertThat(logged).doesNotContain(LAST_NAME);
        assertThat(logged).doesNotContain(ADDRESS);
        assertThat(logged).doesNotContain(NOTES);
        assertThat(logged).doesNotContain(email);
        assertThat(logged).doesNotContain(document);
    }

    @Test
    @DisplayName("017 FR-036: registering, correcting and confirming leave nobody and no link in the log or in a refusal")
    void registeringLeavesNothing() throws Exception {
        Gym gym = FakeOrganization.gym();
        String wrong = "wrong-" + newEmail();
        String email = newEmail();
        Map<String, Object> body = with(with(laura(wrong), "firstName", FIRST_NAME), "lastName", LAST_NAME);
        String document = (String) body.get("documentNumber");
        List<String> said = new ArrayList<>();

        String correction = (String) read(send(gym, body)).get("correction");
        said.add(send(gym, with(body, "birthDate", "2020-01-01")).getContentAsString());
        said.add(send(gym, with(body, "email", "not-an-address-" + document)).getContentAsString());
        said.add(correct(correction, email).getStatus() + "");
        said.add(correct(correction + "x", email).getContentAsString());
        String link = linkSentTo(email);
        said.add(confirm(gym.tenantId(), link + "x").getContentAsString());
        assertThat(confirm(gym.tenantId(), link).getStatus()).isEqualTo(200);
        said.add(confirm(UUID.randomUUID(), link).getContentAsString());
        said.addAll(messages());

        assertThat(String.join("\n", said))
                .doesNotContain(FIRST_NAME, LAST_NAME, wrong, email, document, link, correction, "+57 300 123 4567");
    }

    @Test
    @DisplayName("what the service does log carries the tenant, so it can be traced")
    void tenantIsAvailableForTracing() throws Exception {
        UUID clientId = register("trace-" + UUID.randomUUID() + "@example.com",
                "DOC-" + UUID.randomUUID());

        FakeOrganization.stop();
        try {
            mockMvc.perform(put("/api/v1/clients/{id}/main-branch", clientId)
                    .header("Authorization", bearer("clients.update"))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"branchId\":\"" + UUID.randomUUID() + "\"}")).andReturn();
        } finally {
            FakeOrganization.restart();
        }

        boolean tenantInContext = captured.list.stream()
                .anyMatch(event -> tenant.toString().equals(event.getMDCPropertyMap().get("tenantId")));

        assertThat(tenantInContext).isTrue();
        assertThat(String.join(System.lineSeparator(), messages()))
                .doesNotContain(FIRST_NAME, LAST_NAME);
    }

    private UUID register(String email, String document) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/clients")
                        .header("Authorization", bearer("clients.create"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"documentType":"CC","documentNumber":"%s","firstName":"%s",
                                 "lastName":"%s","email":"%s","address":"%s","notes":"%s"}
                                """.formatted(document, FIRST_NAME, LAST_NAME, email, ADDRESS,
                                NOTES)))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        return UUID.fromString((String) json.readValue(
                result.getResponse().getContentAsString(), Map.class).get("clientId"));
    }

    private List<String> messages() {
        return captured.list.stream()
                .map(event -> event.getFormattedMessage()
                        + (event.getThrowableProxy() == null ? ""
                                : " " + event.getThrowableProxy().getMessage()))
                .toList();
    }

    private String bearer(String... permissions) {
        return "Bearer " + TestTokens.forStaff(tenant, UUID.randomUUID(), permissions);
    }
}
