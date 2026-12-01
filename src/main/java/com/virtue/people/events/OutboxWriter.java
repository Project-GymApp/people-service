package com.virtue.people.events;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import java.util.LinkedHashMap;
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
        // Absent values are JSON null, as 001's envelope says - never "" (spec
        // FR-117). Map.of cannot hold a null, hence the explicit map.
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("eventId", event.eventId().toString());
        envelope.put("eventType", event.eventType());
        envelope.put("eventVersion", event.eventVersion());
        envelope.put("tenantId", event.tenantId() == null ? null : event.tenantId().toString());
        envelope.put("occurredAt", event.occurredAt().toString());
        envelope.put("actorType", event.actorType().name());
        envelope.put("actorStaffId",
                event.actorStaffId() == null ? null : event.actorStaffId().toString());
        envelope.put("payload", event.payload());
        String payload = serialise(envelope);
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
