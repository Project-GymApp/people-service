package com.virtue.people.domain.client;

import com.virtue.people.api.error.ApiException;
import com.virtue.people.api.error.ErrorTypes;
import com.virtue.people.domain.person.Person;
import com.virtue.people.domain.person.PersonEvents;
import com.virtue.people.domain.person.PersonRepository;
import com.virtue.people.domain.staff.Staff;
import com.virtue.people.domain.staff.StaffRepository;
import com.virtue.people.persistence.TenantScope;
import com.virtue.people.security.CurrentActor;
import com.virtue.people.security.TenantContext;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OnlineRegistrants {

    private final ClientRepository clients;
    private final PersonRepository people;
    private final StaffRepository staff;
    private final ClientService clientService;
    private final PersonEvents events;
    private final TenantScope tenantScope;

    OnlineRegistrants(ClientRepository clients, PersonRepository people, StaffRepository staff,
            ClientService clientService, PersonEvents events, TenantScope tenantScope) {
        this.clients = clients;
        this.people = people;
        this.staff = staff;
        this.clientService = clientService;
        this.events = events;
        this.tenantScope = tenantScope;
    }

    public record Awaiting(UUID clientId, String displayName, String email, String phone, Instant registeredAt,
            boolean documentChecked, DocumentMatch documentMatch) {
    }

    public record AwaitingPage(long total, List<Awaiting> items, UUID nextAfter) {
    }

    @Transactional(readOnly = true)
    public AwaitingPage awaitingEnrollment(UUID after, int limit) {
        UUID tenantId = TenantContext.require();
        List<Client> found = clients.awaitingEnrollment(tenantId, after, Limit.of(limit + 1));
        List<Client> visible = found.size() > limit ? found.subList(0, limit) : found;
        Map<UUID, Person> byId = people.findAllById(visible.stream().map(Client::getUserId).toList()).stream()
                .collect(Collectors.toMap(Person::getId, Function.identity()));
        List<Awaiting> items = visible.stream().map(client -> {
            Person person = byId.get(client.getUserId());
            return new Awaiting(client.getId(), person.displayName(), person.getEmail(), person.getPhone(),
                    client.getCreatedAt(), client.getDocumentCheckedAt() != null, matchOf(client, person));
        }).toList();
        return new AwaitingPage(clients.countAwaitingEnrollment(tenantId), items,
                found.size() > limit ? visible.getLast().getId() : null);
    }

    @Transactional(readOnly = true)
    public DocumentMatch matchOf(UUID clientId) {
        Client client = clientService.require(clientId);
        return matchOf(client, people.findById(client.getUserId()).orElseThrow());
    }

    @Transactional
    public void checkDocument(UUID clientId, String ifMatch) {
        clientService.requireVersion(clientId, ifMatch);
        Client client = clientService.require(clientId);
        Person person = people.findById(client.getUserId()).orElseThrow();
        if (person.getDocumentNumber() == null && client.getDocumentMatchUserId() == null) {
            throw ApiException.conflict(ErrorTypes.NO_DOCUMENT, "No document", "That client has no document to check.");
        }
        client.checkDocument(CurrentActor.staffId().orElseThrow());
        events.clientDocumentChecked(clientId);
    }

    @Transactional
    public void enrolled(UUID tenantId, UUID clientId, Instant at) {
        tenantScope.adopt(tenantId);
        clients.markEnrolled(tenantId, clientId, at);
    }

    private DocumentMatch matchOf(Client client, Person person) {
        UUID holder = client.getDocumentMatchUserId();
        if (holder == null || person.getDocumentNumber() != null) {
            return null;
        }
        UUID tenantId = client.getTenantId();
        return new DocumentMatch(holder,
                clients.findByUserIdAndTenantId(holder, tenantId).map(Client::getId).orElse(null),
                staff.findByUserIdAndTenantId(holder, tenantId).map(Staff::getId).orElse(null),
                people.findById(holder).map(Person::displayName).orElseThrow());
    }
}
