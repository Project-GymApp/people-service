package com.virtue.people.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.virtue.people.events.OutboxRecord;
import com.virtue.people.events.OutboxRelay;
import com.virtue.people.events.OutboxRepository;
import com.virtue.people.support.IntegrationTestBase;
import com.virtue.people.support.TestTokens;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

/**
 * An event cannot be lost once the change that caused it has committed, and
 * publishing can never fail the business operation (spec FR-081, SC-015).
 *
 * <h2>What this proves without a broker</h2>
 * The whole suite runs with no RabbitMQ, which is the harder half of the
 * guarantee: every gym operation succeeds, its event is committed with it, and a
 * relay that cannot publish neither loses the row nor marks it done. That is the
 * behaviour during an outage, tested continuously rather than once.
 *
 * <h2>What it does not prove</h2>
 * The successful publish path — marking a row published and redelivering without
 * duplicate effect — needs a running broker. RabbitMQ will not start on this
 * machine (its container cannot read {@code .erlang.cookie} under Docker
 * Desktop's volume permissions), and Testcontainers cannot reach that Docker
 * either. Those two assertions are the outstanding gap in SC-015, and they need
 * an environment with a broker rather than more test code.
 */
class OutboxDeliveryTest extends IntegrationTestBase {

    private final UUID tenant = UUID.randomUUID();
    private final ObjectMapper json = new ObjectMapper();

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private OutboxRepository outbox;

    @Autowired
    private OutboxRelay relay;

    @Autowired
    private TransactionTemplate transactions;

    @Test
    @DisplayName("the event is committed with the change that caused it")
    void eventIsWrittenInTheSameTransaction() throws Exception {
        UUID clientId = registerClient();

        // No waiting, no polling: if the client exists, so does its event. An
        // event published after the commit could be lost in the gap.
        List<OutboxRecord> events = eventsFor(clientId);
        assertThat(events).hasSize(1);
        assertThat(events.getFirst().getEventType()).isEqualTo("people.client.registered");
        assertThat(events.getFirst().getPublishedAt()).isNull();
    }

    @Test
    @DisplayName("gym operations succeed while the broker is unreachable")
    void businessOperationsDoNotDependOnTheBroker() throws Exception {
        // There is no broker in this environment at all. Every operation below
        // still answers, which is the point: publishing must never be able to
        // fail somebody's registration.
        UUID clientId = registerClient();

        MvcResult deactivated = mockMvc.perform(post("/api/v1/clients/{id}/deactivate", clientId)
                .header("Authorization", bearer("clients.update"))).andReturn();

        assertThat(deactivated.getResponse().getStatus()).isEqualTo(200);
        assertThat(eventsFor(clientId)).hasSize(2);
    }

    @Test
    @DisplayName("a relay that cannot publish loses nothing and marks nothing")
    void failedPublishingKeepsTheBacklog() throws Exception {
        UUID clientId = registerClient();

        relay.drain();
        relay.drain();

        List<OutboxRecord> events = eventsFor(clientId);
        assertThat(events).hasSize(1);
        // Still there, still unpublished: the row is the record that the fact
        // has not reached anyone yet.
        assertThat(events.getFirst().getPublishedAt()).isNull();

        // The relay drains the oldest rows in batches, and this database holds
        // every event the suite has produced, so the row above may not be in the
        // batch it just tried. What must be true is that nothing was marked
        // published and that the rows it did try carry their attempt count —
        // otherwise a permanently failing event would be invisible.
        List<OutboxRecord> everything = transactions.execute(status -> outbox.findAll());
        assertThat(everything).allSatisfy(record ->
                assertThat(record.getPublishedAt()).isNull());
        assertThat(everything).anySatisfy(record ->
                assertThat(record.getAttempts()).isPositive());
    }

    @Test
    @DisplayName("every event carries a stable identifier for consumers to deduplicate on")
    void eventsCarryStableIdentifiers() throws Exception {
        UUID first = registerClient();
        UUID second = registerClient();

        List<OutboxRecord> events = transactions.execute(status -> outbox.findAll().stream()
                .filter(record -> record.getPayload().contains(first.toString())
                        || record.getPayload().contains(second.toString()))
                .toList());

        assertThat(events).hasSize(2);
        assertThat(events).extracting(OutboxRecord::getId).doesNotHaveDuplicates();
        assertThat(events).allSatisfy(record ->
                assertThat(record.getPayload()).contains("\"eventId\""));
    }

    private UUID registerClient() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/clients")
                        .header("Authorization", bearer("clients.create"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"firstName":"Ana","lastName":"Ruiz",
                                 "email":"outbox-%s@example.com"}
                                """.formatted(UUID.randomUUID())))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        return UUID.fromString((String) json.readValue(
                result.getResponse().getContentAsString(), Map.class).get("clientId"));
    }

    private List<OutboxRecord> eventsFor(UUID id) {
        return transactions.execute(status -> outbox.findAll().stream()
                .filter(record -> record.getPayload().contains(id.toString()))
                .toList());
    }

    private String bearer(String... permissions) {
        return "Bearer " + TestTokens.forStaff(tenant, UUID.randomUUID(), permissions);
    }
}
