package com.virtue.people.events;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Component
public class DeliveryWriter {

    static final String MESSAGE = "notification.message.send";

    private final OutboxRepository repository;
    private final DeliveryCipher cipher;
    private final ObjectMapper json;

    public DeliveryWriter(OutboxRepository repository, DeliveryCipher cipher, ObjectMapper json) {
        this.repository = repository;
        this.cipher = cipher;
        this.json = json;
    }

    public void write(UUID tenantId, String type, String to, Map<String, String> variables, String link,
            Instant expiresAt) {
        UUID id = UUID.randomUUID();
        Instant now = Instant.now();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("type", type);
        payload.put("to", to);
        payload.put("variables", variables);
        if (link != null) {
            payload.put("capability", link);
            payload.put("capabilityExpiresAt", expiresAt.toString());
        }
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("eventId", id.toString());
        envelope.put("eventType", MESSAGE);
        envelope.put("eventVersion", 1);
        envelope.put("tenantId", tenantId.toString());
        envelope.put("occurredAt", now.toString());
        envelope.put("actorType", ActorType.SYSTEM.name());
        envelope.put("actorStaffId", null);
        envelope.put("payload", payload);
        repository.save(OutboxRecord.delivery(id, tenantId, MESSAGE,
                cipher.seal(json.writeValueAsString(envelope), id), expiresAt, now));
    }
}
