package com.virtue.people.domain.client;

import com.virtue.people.api.paging.Page;
import com.virtue.people.api.paging.PageRequest;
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

/**
 * Finding a member again: by name at the front desk, by document when they have
 * forgotten it, by branch when a location closes.
 *
 * <p>Always bounded and paged (spec FR-013). An unbounded list over a gym's whole
 * membership is both a denial-of-service surface and a bulk personal-data
 * surface, and no source asks for one.
 */
@Service
public class ClientSearchService {

    private final ClientRepository clients;
    private final PersonRepository people;

    public ClientSearchService(ClientRepository clients, PersonRepository people) {
        this.clients = clients;
        this.people = people;
    }

    @Transactional(readOnly = true)
    public Page<ClientSummary> search(Filters filters, PageRequest page) {
        UUID tenantId = TenantContext.require();

        // One row more than asked for, so the cursor can be set without a second
        // count query that would disagree with this one under concurrent writes.
        List<Client> found = clients.search(tenantId, filters.status(), filters.branchId(),
                filters.document(), lower(filters.email()), prefix(filters.name()),
                filters.after(page), Limit.of(page.limit() + 1));

        boolean more = found.size() > page.limit();
        List<Client> visible = more ? found.subList(0, page.limit()) : found;

        Map<UUID, Person> byId = people.findAllById(
                        visible.stream().map(Client::getUserId).toList()).stream()
                .collect(Collectors.toMap(Person::getId, Function.identity()));

        List<ClientSummary> items = visible.stream()
                .map(client -> ClientSummary.of(client, byId.get(client.getUserId())))
                .toList();

        return more
                ? Page.of(items, PageRequest.encode(visible.getLast().getId()))
                : Page.last(items);
    }

    private static String lower(String value) {
        return value == null || value.isBlank() ? null : value.trim().toLowerCase(Locale.ROOT);
    }

    /** Matching is by prefix: "ana" finds Ana Ruiz, and the index can serve it. */
    private static String prefix(String name) {
        String normalised = lower(name);
        return normalised == null ? null : normalised + "%";
    }

    /** Every filter optional; null means "do not narrow by this". */
    public record Filters(String name, String document, String email, ActivationStatus status,
            UUID branchId) {

        UUID after(PageRequest page) {
            return page.after().orElse(null);
        }
    }

    /**
     * What a list row shows. Enough to recognise someone and call them; not their
     * address, emergency contact, observations or custom fields, none of which
     * belong in a screen showing hundreds of people at once.
     */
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
