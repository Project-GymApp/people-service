package com.virtue.people.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.virtue.people.support.FakeOrganization;
import com.virtue.people.support.IntegrationTestBase;
import com.virtue.people.support.TestTokens;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.ObjectMapper;

/**
 * Personal data must not reach a log, a metric or a trace; tenant identity must
 * (Constitution X, spec FR-072, SC-016).
 *
 * <p>This is the service where it actually bites. Everywhere else in Virtue
 * holds identifiers; here the rows are people's names, documents, addresses and
 * whatever the gym decided to ask them. A log line is the easiest place for that
 * to escape, because nobody thinks of a log as a place data goes.
 *
 * <p>The person below is given distinctive values so any leak is unmistakable,
 * and the whole logger output is captured across the operations most likely to
 * log something: registration, update, search, deactivation, and a failure.
 */
class LogPrivacyTest extends IntegrationTestBase {

    private static final String FIRST_NAME = "Nombredistintivo";
    private static final String LAST_NAME = "Apellidodistintivo";
    private static final String ADDRESS = "Direccion Muy Particular 99";
    private static final String NOTES = "Observacion Confidencial";

    private final UUID tenant = UUID.randomUUID();
    private final ObjectMapper json = new ObjectMapper();

    private ListAppender<ILoggingEvent> captured;

    @Autowired
    private MockMvc mockMvc;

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
        // A failure too: an error path is where a well-meaning log line most
        // often includes "the record that caused it".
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
    @DisplayName("what the service does log carries the tenant, so it can be traced")
    void tenantIsAvailableForTracing() throws Exception {
        UUID clientId = register("trace-" + UUID.randomUUID() + "@example.com",
                "DOC-" + UUID.randomUUID());

        // A clean request logs nothing at all, which is itself the privacy
        // posture. So drive the one path that does log inside a tenant-scoped
        // request: Organization unreachable while validating a branch.
        FakeOrganization.stop();
        try {
            mockMvc.perform(put("/api/v1/clients/{id}/main-branch", clientId)
                    .header("Authorization", bearer("clients.update"))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"branchId\":\"" + UUID.randomUUID() + "\"}")).andReturn();
        } finally {
            FakeOrganization.restart();
        }

        // Telemetry must answer "which gym did this happen in" without answering
        // "who was it about" (Constitution X).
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
