package com.virtue.people.events;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record DomainEvent(
        UUID eventId,
        String eventType,
        int eventVersion,
        UUID tenantId,
        Instant occurredAt,
        ActorType actorType,
        UUID actorStaffId,
        Map<String, Object> payload) {

    public static DomainEvent staffAction(String eventType, UUID tenantId, UUID staffId,
            Map<String, Object> payload) {
        return new DomainEvent(UUID.randomUUID(), eventType, 1, tenantId, Instant.now(),
                ActorType.STAFF, staffId, payload);
    }

    public static DomainEvent clientAction(String eventType, UUID tenantId,
            Map<String, Object> payload) {
        return new DomainEvent(UUID.randomUUID(), eventType, 1, tenantId, Instant.now(),
                ActorType.CLIENT, null, payload);
    }

    public static DomainEvent systemAction(String eventType, UUID tenantId,
            Map<String, Object> payload) {
        return new DomainEvent(UUID.randomUUID(), eventType, 1, tenantId, Instant.now(),
                ActorType.SYSTEM, null, payload);
    }
}
