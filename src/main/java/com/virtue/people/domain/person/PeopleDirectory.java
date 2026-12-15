package com.virtue.people.domain.person;

import com.virtue.people.api.error.ApiException;
import com.virtue.people.domain.client.Client;
import com.virtue.people.domain.client.ClientRepository;
import com.virtue.people.domain.position.Position;
import com.virtue.people.domain.position.PositionRepository;
import com.virtue.people.domain.staff.Staff;
import com.virtue.people.domain.staff.StaffRepository;
import com.virtue.people.persistence.TenantScope;
import com.virtue.people.security.TenantContext;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * What other services are allowed to learn about a person.
 *
 * <p>Deliberately narrower than the tenant-facing view: identity, status,
 * display name, main branch, and an employee's job title. Never a document,
 * contact detail, address, emergency contact, observation or custom field value
 * Enrolling someone does not require knowing their address, and a
 * platform where every service holds every detail is one leak away from holding
 * it publicly.
 *
 * <p>These are projections built by hand rather than serialised entities.
 * Serialising an entity is precisely how a field added next year escapes into a
 * contract nobody re-read.
 */
@Service
public class PeopleDirectory {

    private final PersonRepository people;
    private final ClientRepository clients;
    private final StaffRepository staff;
    private final PositionRepository positions;
    private final TenantScope tenantScope;

    public PeopleDirectory(PersonRepository people, ClientRepository clients,
            StaffRepository staff, PositionRepository positions, TenantScope tenantScope) {
        this.people = people;
        this.clients = clients;
        this.staff = staff;
        this.positions = positions;
        this.tenantScope = tenantScope;
    }

    /**
     * Resolves a login identifier at sign-in.
     *
     * <p>Carries no secret in either direction: this service holds none, and Auth
     * verifies the password against its own store. The answer is the same shape
     * whether or not the identifier exists, so the call cannot be used to
     * discover who has an account.
     *
     * <p>The tenant comes from the request body: the caller has no session yet,
     * which is the whole point of the call.
     */
    @Transactional(readOnly = true)
    public LoginIdentity resolveLogin(UUID tenantId, String email) {
        tenantScope.adopt(tenantId);

        Optional<Person> person = people.findByTenantAndEmail(tenantId, email);
        if (person.isEmpty()) {
            return LoginIdentity.notFound();
        }

        Optional<Staff> profile = staff.findByUserIdAndTenantId(person.get().getId(), tenantId);
        Optional<Client> client = clients.findByUserIdAndTenantId(person.get().getId(), tenantId);
        // Null ids are how Auth learns which profiles this person may sign in
        // as. A profile's status alone is enough for its decision, because no
        // profile can be active under an inactive person.
        return new LoginIdentity(true, person.get().getId(),
                profile.map(Staff::getId).orElse(null),
                profile.map(p -> p.getStatus().name()).orElse(null),
                client.map(Client::getId).orElse(null),
                client.map(c -> c.getStatus().name()).orElse(null));
    }

    /**
     * A client's login address, for Auth alone (013 C35): giving portal access
     * and telling the old address that the email is changing. The address
     * leaves this service only here and in login resolution.
     */
    @Transactional(readOnly = true)
    public ClientLoginAddress clientLoginAddress(UUID clientId) {
        UUID tenantId = TenantContext.require();
        Client client = clients.findByIdAndTenantId(clientId, tenantId)
                .orElseThrow(() -> ApiException.notFound("That client"));
        Person person = requirePerson(client.getUserId(), tenantId);
        return new ClientLoginAddress(client.getId(), client.getUserId(), person.getEmail(),
                person.displayName(), client.getStatus().name());
    }

    /** A client, as another service is allowed to see them. */
    @Transactional(readOnly = true)
    public PersonSummary clientSummary(UUID clientId) {
        UUID tenantId = TenantContext.require();
        Client client = clients.findByIdAndTenantId(clientId, tenantId)
                .orElseThrow(() -> ApiException.notFound("That client"));
        Person person = requirePerson(client.getUserId(), tenantId);

        return PersonSummary.ofClient(client, person);
    }

    /** An employee, likewise. */
    @Transactional(readOnly = true)
    public PersonSummary staffSummary(UUID staffId) {
        UUID tenantId = TenantContext.require();
        Staff profile = staff.findByIdAndTenantId(staffId, tenantId)
                .orElseThrow(() -> ApiException.notFound("That employee"));
        Person person = requirePerson(profile.getUserId(), tenantId);
        String positionName = positions.findByIdAndTenantId(profile.getPositionId(), tenantId)
                .map(Position::getName)
                .orElse(null);

        return PersonSummary.ofStaff(profile, person, positionName);
    }

    /**
     * Many at once, because Reporting listing a hundred payments
     * should not make a hundred calls across a service boundary.
     *
     * <p>Unknown identifiers are omitted rather than raising: a report naming a
     * record this gym cannot see is a report with a gap, not a failure.
     */
    @Transactional(readOnly = true)
    public BulkSummaries summaries(List<UUID> clientIds, List<UUID> staffIds) {
        UUID tenantId = TenantContext.require();

        List<Client> foundClients = clientIds == null || clientIds.isEmpty()
                ? List.of()
                : clients.findByTenantIdAndIdIn(tenantId, clientIds);
        List<Staff> foundStaff = staffIds == null || staffIds.isEmpty()
                ? List.of()
                : staff.findByTenantIdAndIdIn(tenantId, staffIds);

        Map<UUID, Person> byId = people.findAllById(
                        java.util.stream.Stream.concat(
                                        foundClients.stream().map(Client::getUserId),
                                        foundStaff.stream().map(Staff::getUserId))
                                .distinct()
                                .toList()).stream()
                .collect(Collectors.toMap(Person::getId, Function.identity()));

        Map<UUID, String> positionNames = positions.findByTenantIdOrderByNameAsc(tenantId).stream()
                .collect(Collectors.toMap(Position::getId, Position::getName));

        return new BulkSummaries(
                foundClients.stream()
                        .map(client -> PersonSummary.ofClient(client, byId.get(client.getUserId())))
                        .toList(),
                foundStaff.stream()
                        .map(profile -> PersonSummary.ofStaff(profile, byId.get(profile.getUserId()),
                                positionNames.get(profile.getPositionId())))
                        .toList());
    }

    /**
     * The gym's clients for a report: exactly identity, status, main branch and
     * registration date. Never a document, contact, birth date or custom field.
     */
    @Transactional(readOnly = true)
    public ClientPage clientList(ActivationStatus status, UUID mainBranchId, int offset, int limit) {
        UUID tenantId = TenantContext.require();
        // One extra row tells whether another page follows.
        List<Object[]> rows = clients.listForReport(tenantId, status, mainBranchId, new OffsetLimit(offset, limit + 1));
        List<ClientListing> items = rows.stream().limit(limit).map(r -> {
            Client c = (Client) r[0];
            Person p = (Person) r[1];
            return new ClientListing(c.getId(), p.displayName(), c.getStatus().name(), c.getMainBranchId(),
                    c.getRegistrationDate());
        }).toList();
        return new ClientPage(items, rows.size() > limit ? String.valueOf(offset + limit) : null);
    }

    /** Client counts by status, by main branch or for the whole gym. */
    @Transactional(readOnly = true)
    public ClientCounts clientCounts(boolean byMainBranch) {
        UUID tenantId = TenantContext.require();
        Map<UUID, long[]> by = new java.util.LinkedHashMap<>();
        UUID none = new UUID(0, 0);
        for (Object[] r : clients.countByBranchAndStatus(tenantId)) {
            UUID key = byMainBranch ? (r[0] == null ? none : (UUID) r[0]) : none;
            long[] n = by.computeIfAbsent(key, k -> new long[2]);
            n[r[1] == ActivationStatus.ACTIVE ? 0 : 1] += (Long) r[2];
        }
        return new ClientCounts(by.entrySet().stream()
                .map(e -> new ClientCount(e.getKey().equals(none) ? null : e.getKey(), e.getValue()[0], e.getValue()[1]))
                .toList());
    }

    /** Paging by an exact offset - PageRequest only knows whole pages of one size. */
    record OffsetLimit(long offset, int limit) implements org.springframework.data.domain.Pageable {
        @Override public int getPageNumber() { return (int) (offset / limit); }
        @Override public int getPageSize() { return limit; }
        @Override public long getOffset() { return offset; }
        @Override public org.springframework.data.domain.Sort getSort() { return org.springframework.data.domain.Sort.unsorted(); }
        @Override public org.springframework.data.domain.Pageable next() { return new OffsetLimit(offset + limit, limit); }
        @Override public org.springframework.data.domain.Pageable previousOrFirst() { return new OffsetLimit(Math.max(0, offset - limit), limit); }
        @Override public org.springframework.data.domain.Pageable first() { return new OffsetLimit(0, limit); }
        @Override public org.springframework.data.domain.Pageable withPage(int page) { return new OffsetLimit((long) page * limit, limit); }
        @Override public boolean hasPrevious() { return offset > 0; }
    }

    public record ClientListing(UUID clientId, String displayName, String status, UUID mainBranchId,
            java.time.LocalDate registrationDate) {
    }

    public record ClientPage(List<ClientListing> items, String nextCursor) {
    }

    public record ClientCount(UUID mainBranchId, long active, long inactive) {
    }

    public record ClientCounts(List<ClientCount> groups) {
    }

    private Person requirePerson(UUID userId, UUID tenantId) {
        return people.findByIdAndTenantId(userId, tenantId)
                .orElseThrow(() -> ApiException.notFound("That person"));
    }

    /** No secret, in either direction. */
    public record LoginIdentity(boolean found, UUID userId, UUID staffId, String staffStatus,
            UUID clientId, String clientStatus) {

        static LoginIdentity notFound() {
            return new LoginIdentity(false, null, null, null, null, null);
        }
    }

    public record ClientLoginAddress(UUID clientId, UUID userId, String email, String displayName,
            String status) {
    }

    public record PersonSummary(UUID clientId, UUID staffId, UUID userId, String displayName,
            String status, UUID mainBranchId, String positionName) {

        static PersonSummary ofClient(Client client, Person person) {
            return new PersonSummary(client.getId(), null, client.getUserId(),
                    person == null ? null : person.displayName(),
                    client.getStatus().name(), client.getMainBranchId(), null);
        }

        static PersonSummary ofStaff(Staff profile, Person person, String positionName) {
            return new PersonSummary(null, profile.getId(), profile.getUserId(),
                    person == null ? null : person.displayName(),
                    profile.getStatus().name(), profile.getMainBranchId(), positionName);
        }
    }

    public record BulkSummaries(List<PersonSummary> clients, List<PersonSummary> staff) {
    }
}
