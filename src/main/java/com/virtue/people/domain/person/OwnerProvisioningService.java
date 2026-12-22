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
        Staff profile = staff.save(
                Staff.hire(tenantId, person.getId(), position.getId(), LocalDate.now(), null));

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

    public record ProvisionedOwner(UUID userId, UUID staffId, UUID positionId, boolean created) {
    }
}
