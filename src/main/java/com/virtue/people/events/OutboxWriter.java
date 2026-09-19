package com.virtue.people.events;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Appends an event inside the transaction making the business change, so the two
 * commit together and publishing afterwards cannot fail the operation.
 */
@Component
public class OutboxWriter {

    private final OutboxRepository repository;
    private final ObjectMapper objectMapper;

    public OutboxWriter(OutboxRepository repository, ObjectMapper objectMapper) {
        this.repository = repository;
        this.objectMapper = objectMapper;
    }

    public void append(DomainEvent event) {
        String payload = serialise(Map.of(
                "eventId", event.eventId().toString(),
                "eventType", event.eventType(),
                "eventVersion", event.eventVersion(),
                "tenantId", event.tenantId() == null ? "" : event.tenantId().toString(),
                "occurredAt", event.occurredAt().toString(),
                "actorType", event.actorType().name(),
                "actorStaffId", event.actorStaffId() == null ? "" : event.actorStaffId().toString(),
                "payload", event.payload()));
        repository.save(new OutboxRecord(event.eventId(), event.tenantId(),
                event.eventType(), payload, event.occurredAt()));
    }

    private String serialise(Map<String, Object> envelope) {
        try {
            return objectMapper.writeValueAsString(envelope);
        } catch (JacksonException e) {
            // Fail the business transaction rather than lose an auditable action.
            throw new IllegalStateException("Could not serialise event " + envelope.get("eventType"), e);
        }
    }
}
