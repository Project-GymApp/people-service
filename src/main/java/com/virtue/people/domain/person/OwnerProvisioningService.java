package com.virtue.people.domain.person;

import com.virtue.people.domain.position.Position;
import com.virtue.people.domain.position.PositionRepository;
import com.virtue.people.domain.staff.Staff;
import com.virtue.people.domain.staff.StaffRepository;
import com.virtue.people.events.DomainEvent;
import com.virtue.people.events.OutboxWriter;
import com.virtue.people.persistence.TenantScope;
import java.time.LocalDate;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Step three of tenant provisioning (001 FR-215): the owner, as a person with an
 * employee profile, inside a gym that has none yet.
 *
 * <p>Nothing in Virtue can be signed into until this has run. Organization
 * creates the tenant with no owner, this creates the person Auth will give
 * credentials to, and Organization then records them as owner — which is the
 * order that breaks the tenant/owner cycle 001 FR-246 forbids.
 *
 * <h2>Why it calls nobody</h2>
 * It does not call Organization to check the tenant exists. The operator has
 * just created it there, calling back would reintroduce that cycle, and a
 * service that needs another running to start has a boot ordering 001 FR-263
 * forbids. An unusable tenant simply stays unusable until the sequence finishes.
 *
 * <h2>Why there is no idempotency-key table</h2>
 * The person's natural key within the tenant — their email, or their document —
 * already identifies the thing being created, so a retry finds it and resumes
 * from wherever the interruption left the sequence. A key table would be a
 * second source of truth for a question the data already answers.
 *
 * <p>It creates <strong>no credential and enables no sign-in</strong>: that is
 * step four, and it belongs to Auth (spec FR-055).
 */
@Service
public class OwnerProvisioningService {

    private final PersonRepository people;
    private final PositionRepository positions;
    private final StaffRepository staff;
    private final OutboxWriter outbox;
    private final TenantScope tenantScope;

    public OwnerProvisioningService(PersonRepository people, PositionRepository positions,
            StaffRepository staff, OutboxWriter outbox, TenantScope tenantScope) {
        this.people = people;
        this.positions = positions;
        this.staff = staff;
        this.outbox = outbox;
        this.tenantScope = tenantScope;
    }

    @Transactional
    public ProvisionedOwner provisionOwner(UUID tenantId, OwnerDetails details) {
        // Operator work carries no tenant context; the writes below are
        // tenant-scoped and the policies would reject them without this.
        tenantScope.adopt(tenantId);

        Position position = positions.findByTenantAndName(tenantId, details.positionName())
                .orElseGet(() -> positions.save(
                        Position.create(tenantId, details.positionName(),
                                "Created during provisioning", null)));

        Optional<Person> existing = findExisting(tenantId, details);
        if (existing.isPresent()) {
            Person person = existing.get();
            Optional<Staff> profile = staff.findByUserIdAndTenantId(person.getId(), tenantId);
            if (profile.isPresent()) {
                return new ProvisionedOwner(person.getId(), profile.get().getId(),
                        position.getId(), false);
            }
            return new ProvisionedOwner(person.getId(),
                    hire(tenantId, person, position).getId(), position.getId(), true);
        }

        Person person = people.save(Person.register(tenantId,
                details.documentType(), details.documentNumber(),
                details.firstName(), details.lastName(), details.birthDate(), details.gender(),
                details.email(), details.phone(), null, null));

        return new ProvisionedOwner(person.getId(), hire(tenantId, person, position).getId(),
                position.getId(), true);
    }

    private Staff hire(UUID tenantId, Person person, Position position) {
        // No main branch: the gym may have none yet (spec FR-057).
        Staff profile = staff.save(
                Staff.hire(tenantId, person.getId(), position.getId(), LocalDate.now(), null));

        // Attributed to the system: there is no staff actor at provisioning time,
        // because this is the first employee the gym has (spec FR-058).
        outbox.append(DomainEvent.systemAction("people.staff.registered", tenantId, Map.of(
                "staffId", profile.getId().toString(),
                "userId", person.getId().toString(),
                "displayName", person.displayName())));
        return profile;
    }

    private Optional<Person> findExisting(UUID tenantId, OwnerDetails details) {
        if (details.email() != null) {
            Optional<Person> byEmail = people.findByTenantAndEmail(tenantId, details.email());
            if (byEmail.isPresent()) {
                return byEmail;
            }
        }
        if (details.documentNumber() != null) {
            return people.findByTenantAndDocument(tenantId, details.documentType(),
                    details.documentNumber());
        }
        return Optional.empty();
    }

    public record OwnerDetails(
            String documentType,
            String documentNumber,
            String firstName,
            String lastName,
            LocalDate birthDate,
            String gender,
            String email,
            String phone,
            String positionName) {
    }

    /** {@code created} is false when a retry found the work already done. */
    public record ProvisionedOwner(UUID userId, UUID staffId, UUID positionId, boolean created) {
    }
}
