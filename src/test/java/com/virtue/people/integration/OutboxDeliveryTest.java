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

        List<OutboxRecord> events = eventsFor(clientId);
        assertThat(events).hasSize(1);
        assertThat(events.getFirst().getEventType()).isEqualTo("people.client.registered");
        assertThat(events.getFirst().getPublishedAt()).isNull();
    }

    @Test
    @DisplayName("gym operations succeed while the broker is unreachable")
    void businessOperationsDoNotDependOnTheBroker() throws Exception {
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
        assertThat(events.getFirst().getPublishedAt()).isNull();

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
                .filter(record -> record.getKind() == OutboxRecord.Kind.EVENT)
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
                .filter(record -> record.getKind() == OutboxRecord.Kind.EVENT)
                .filter(record -> record.getPayload().contains(id.toString()))
                .toList());
    }

    private String bearer(String... permissions) {
        return "Bearer " + TestTokens.forStaff(tenant, UUID.randomUUID(), permissions);
    }
}
