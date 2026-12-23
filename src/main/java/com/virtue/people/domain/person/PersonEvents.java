package com.virtue.people.domain.person;

import com.virtue.people.domain.client.RegisteredBy;
import com.virtue.people.events.DomainEvent;
import com.virtue.people.events.OutboxWriter;
import com.virtue.people.security.CurrentActor;
import com.virtue.people.security.TenantContext;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
public class PersonEvents {

    private final OutboxWriter outbox;

    public PersonEvents(OutboxWriter outbox) {
        this.outbox = outbox;
    }

    public void clientRegistered(UUID clientId, UUID userId, String displayName, UUID branchId,
            RegisteredBy registeredBy) {
        Map<String, Object> payload = Map.of(
                "clientId", clientId.toString(),
                "userId", userId.toString(),
                "displayName", displayName,
                "mainBranchId", branchId == null ? "" : branchId.toString(),
                "registeredBy", registeredBy.name());
        if (registeredBy == RegisteredBy.SELF) {
            outbox.append(DomainEvent.clientAction("people.client.registered", TenantContext.require(), payload));
        } else {
            publish("people.client.registered", payload);
        }
    }

    public void clientUpdated(UUID clientId, java.util.List<String> changedFields) {
        publish("people.client.updated", Map.of(
                "clientId", clientId.toString(),
                "changedFields", changedFields));
    }

    public void clientUpdatedByThemself(UUID clientId) {
        outbox.append(DomainEvent.clientAction("people.client.updated", TenantContext.require(), Map.of(
                "clientId", clientId.toString(),
                "changedFields", java.util.List.of("person"))));
    }

    public void clientDocumentChecked(UUID clientId) {
        publish("people.client.documentChecked", Map.of("clientId", clientId.toString()));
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
        outbox.append(CurrentActor.staffId()
                .map(staffId -> DomainEvent.staffAction(eventType, tenantId, staffId, payload))
                .orElseGet(() -> DomainEvent.systemAction(eventType, tenantId, payload)));
    }
}
