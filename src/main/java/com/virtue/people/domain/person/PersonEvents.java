package com.virtue.people.domain.person;

import com.virtue.people.events.DomainEvent;
import com.virtue.people.events.OutboxWriter;
import com.virtue.people.security.CurrentActor;
import com.virtue.people.security.TenantContext;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Publishes the facts this service owns, each attributed to whoever caused it.
 *
 * <p>Payloads carry identifiers, a display name and the names of changed fields
 * — never a document, contact detail, address, emergency contact, observation or
 * custom field value. They are built here rather than by
 * serialising an entity, because serialising an entity is exactly how personal
 * data escapes into a message nobody meant to send.
 */
@Component
public class PersonEvents {

    private final OutboxWriter outbox;

    public PersonEvents(OutboxWriter outbox) {
        this.outbox = outbox;
    }

    public void clientRegistered(UUID clientId, UUID userId, String displayName, UUID branchId) {
        publish("people.client.registered", Map.of(
                "clientId", clientId.toString(),
                "userId", userId.toString(),
                "displayName", displayName,
                "mainBranchId", branchId == null ? "" : branchId.toString()));
    }

    public void clientUpdated(UUID clientId, java.util.List<String> changedFields) {
        publish("people.client.updated", Map.of(
                "clientId", clientId.toString(),
                "changedFields", changedFields));
    }

    /** The client changed their own phone or email (013 FR-028): same record as staff's, actor the client. */
    public void clientUpdatedByThemself(UUID clientId) {
        outbox.append(DomainEvent.clientAction("people.client.updated", TenantContext.require(), Map.of(
                "clientId", clientId.toString(),
                "changedFields", java.util.List.of("person"))));
    }

    public void clientDeactivated(UUID clientId) {
        publish("people.client.deactivated", Map.of("clientId", clientId.toString()));
    }

    public void clientBranchChanged(UUID clientId, UUID from, UUID to) {
        publish("people.client.branchChanged", Map.of(
                "clientId", clientId.toString(),
                "fromBranchId", from == null ? "" : from.toString(),
                "toBranchId", to == null ? "" : to.toString()));
    }

    public void staffRegistered(UUID staffId, UUID userId, String displayName) {
        publish("people.staff.registered", Map.of(
                "staffId", staffId.toString(),
                "userId", userId.toString(),
                "displayName", displayName));
    }

    public void staffUpdated(UUID staffId, java.util.List<String> changedFields) {
        publish("people.staff.updated", Map.of(
                "staffId", staffId.toString(),
                "changedFields", changedFields));
    }

    /** Auth consumes this to destroy the credential and revoke the sessions. */
    public void staffDeactivated(UUID staffId) {
        publish("people.staff.deactivated", Map.of("staffId", staffId.toString()));
    }

    public void staffBranchChanged(UUID staffId, UUID from, UUID to) {
        publish("people.staff.branchChanged", Map.of(
                "staffId", staffId.toString(),
                "fromBranchId", from == null ? "" : from.toString(),
                "toBranchId", to == null ? "" : to.toString()));
    }

    private void publish(String eventType, Map<String, Object> payload) {
        UUID tenantId = TenantContext.require();
        // The acting employee, or the system when there is none — provisioning
        // creates the gym's first employee, so no staff actor exists yet.
        outbox.append(CurrentActor.staffId()
                .map(staffId -> DomainEvent.staffAction(eventType, tenantId, staffId, payload))
                .orElseGet(() -> DomainEvent.systemAction(eventType, tenantId, payload)));
    }
}
