package com.virtue.people.domain.client;

import com.virtue.people.domain.person.ActivationStatus;
import com.virtue.people.domain.person.Person;
import com.virtue.people.domain.person.PersonRepository;
import com.virtue.people.security.TenantContext;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ClientSearchService {

    private final ClientRepository clients;
    private final PersonRepository people;

    public ClientSearchService(ClientRepository clients, PersonRepository people) {
        this.clients = clients;
        this.people = people;
    }

    @Transactional(readOnly = true)
    public Found search(Filters filters, UUID after, int limit) {
        UUID tenantId = TenantContext.require();

        List<Client> found = clients.search(tenantId, filters.status(), filters.branchId(),
                filters.document(), lower(filters.email()), prefix(filters.name()),
                after, Limit.of(limit + 1));

        boolean more = found.size() > limit;
        List<Client> visible = more ? found.subList(0, limit) : found;

        Map<UUID, Person> byId = people.findAllById(
                        visible.stream().map(Client::getUserId).toList()).stream()
                .collect(Collectors.toMap(Person::getId, Function.identity()));

        List<ClientSummary> items = visible.stream()
                .map(client -> ClientSummary.of(client, byId.get(client.getUserId())))
                .toList();

        return new Found(items, more ? visible.getLast().getId() : null);
    }

    private static String lower(String value) {
        return value == null || value.isBlank() ? null : value.trim().toLowerCase(Locale.ROOT);
    }

    private static String prefix(String name) {
        String normalised = lower(name);
        return normalised == null ? null : normalised + "%";
    }

    public record Filters(String name, String document, String email, ActivationStatus status,
            UUID branchId) {
    }

    public record Found(List<ClientSummary> items, UUID nextAfter) {
    }

    public record ClientSummary(UUID clientId, UUID userId, String displayName, String documentNumber,
            String email, String phone, ActivationStatus status, UUID mainBranchId) {

        static ClientSummary of(Client client, Person person) {
            return new ClientSummary(client.getId(), client.getUserId(),
                    person == null ? null : person.displayName(),
                    person == null ? null : person.getDocumentNumber(),
                    person == null ? null : person.getEmail(),
                    person == null ? null : person.getPhone(),
                    client.getStatus(), client.getMainBranchId());
        }
    }
}
