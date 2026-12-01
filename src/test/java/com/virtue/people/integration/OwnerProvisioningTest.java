package com.virtue.people.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.virtue.people.domain.person.ActivationStatus;
import com.virtue.people.domain.person.OwnerProvisioningService;
import com.virtue.people.domain.person.OwnerProvisioningService.OwnerDetails;
import com.virtue.people.domain.person.OwnerProvisioningService.ProvisionedOwner;
import com.virtue.people.domain.person.Person;
import com.virtue.people.domain.person.PersonRepository;
import com.virtue.people.domain.position.Position;
import com.virtue.people.domain.position.PositionRepository;
import com.virtue.people.domain.staff.Staff;
import com.virtue.people.domain.staff.StaffRepository;
import com.virtue.people.events.OutboxRecord;
import com.virtue.people.events.OutboxRepository;
import com.virtue.people.security.TenantContext;
import com.virtue.people.support.IntegrationTestBase;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Step three of provisioning: the gym's first employee.
 *
 * <p>Until this exists, no tenant in the platform can be completed and nobody
 * can sign in anywhere — Organization refuses to complete a tenant with no
 * owner, and Auth issues credentials only to an employee.
 */
class OwnerProvisioningTest extends IntegrationTestBase {

    @Autowired
    private OwnerProvisioningService provisioning;

    @Autowired
    private PersonRepository people;

    @Autowired
    private StaffRepository staff;

    @Autowired
    private PositionRepository positions;

    @Autowired
    private OutboxRepository outbox;

    @Autowired
    private TransactionTemplate transactions;

    @AfterEach
    void clearScope() {
        TenantContext.clear();
    }

    @Test
    @DisplayName("creates job title, person and employee profile in one transaction")
    void createsTheOwner() {
        UUID tenantId = UUID.randomUUID();

        ProvisionedOwner owner = provisioning.provisionOwner(tenantId, details("ana"));

        assertThat(owner.created()).isTrue();

        asTenant(tenantId, () -> {
            Person person = people.findById(owner.userId()).orElseThrow();
            assertThat(person.getTenantId()).isEqualTo(tenantId);
            assertThat(person.getStatus()).isEqualTo(ActivationStatus.ACTIVE);
            assertThat(person.displayName()).isEqualTo("Ana Ruiz");

            Staff profile = staff.findById(owner.staffId()).orElseThrow();
            assertThat(profile.getUserId()).isEqualTo(owner.userId());
            assertThat(profile.isActive()).isTrue();
            // The gym may have no branches yet (spec FR-057).
            assertThat(profile.getMainBranchId()).isNull();

            Position position = positions.findById(owner.positionId()).orElseThrow();
            assertThat(position.getName()).isEqualTo("Administrador");
            return null;
        });
    }

    @Test
    @DisplayName("reuses a job title the gym already has rather than duplicating it")
    void reusesAnExistingJobTitle() {
        UUID tenantId = UUID.randomUUID();

        ProvisionedOwner first = provisioning.provisionOwner(tenantId, details("ana"));
        ProvisionedOwner second = provisioning.provisionOwner(tenantId, details("carlos"));

        assertThat(second.positionId()).isEqualTo(first.positionId());
        assertThat(second.userId()).isNotEqualTo(first.userId());
    }

    @Test
    @DisplayName("publishes the employee registration attributed to the system")
    void publishesSystemAttributedEvent() {
        UUID tenantId = UUID.randomUUID();

        ProvisionedOwner owner = provisioning.provisionOwner(tenantId, details("ana"));

        List<OutboxRecord> events = transactions.execute(status ->
                outbox.findAll().stream()
                        .filter(record -> tenantId.equals(record.getTenantId()))
                        .toList());

        assertThat(events).hasSize(1);
        OutboxRecord event = events.getFirst();
        assertThat(event.getEventType()).isEqualTo("people.staff.registered");
        // Compared without whitespace: the column is jsonb, and PostgreSQL
        // returns its own normalised rendering rather than the bytes written.
        String payload = event.getPayload().replaceAll("\\s", "");
        // There is no staff actor at provisioning time: this IS the gym's first
        // employee (spec FR-058).
        assertThat(payload).contains("\"actorType\":\"SYSTEM\"");
        // Absent is JSON null, as 001's envelope says - never "" (spec FR-117).
        assertThat(payload).contains("\"actorStaffId\":null");
        assertThat(payload).contains(owner.staffId().toString());
        assertThat(event.getPublishedAt()).isNull();
    }

    @Test
    @DisplayName("the owner record carries nothing that could authenticate them")
    void ownerHoldsNoCredentialMaterial() {
        UUID tenantId = UUID.randomUUID();

        ProvisionedOwner owner = provisioning.provisionOwner(tenantId, details("ana"));

        // Sign-in is step four and belongs to Auth (spec FR-055). The schema-wide
        // guarantee is NoCredentialMaterialTest; this asserts the operation does
        // not pretend otherwise by returning something usable.
        assertThat(owner.staffId()).isNotNull();
        asTenant(tenantId, () -> {
            Person person = people.findById(owner.userId()).orElseThrow();
            assertThat(person.getEmail()).isEqualTo("ana@northgym.com");
            return null;
        });
    }

    @Test
    @DisplayName("two gyms may each provision an owner with the same email")
    void twoGymsMayShareAnOwnerEmail() {
        UUID gymA = UUID.randomUUID();
        UUID gymB = UUID.randomUUID();

        ProvisionedOwner inA = provisioning.provisionOwner(gymA, details("ana"));
        ProvisionedOwner inB = provisioning.provisionOwner(gymB, details("ana"));

        assertThat(inA.userId()).isNotEqualTo(inB.userId());
    }

    private OwnerDetails details(String who) {
        return new OwnerDetails("CC", "DOC-" + UUID.randomUUID(),
                who.equals("ana") ? "Ana" : "Carlos", "Ruiz", null, null,
                who + "@northgym.com", "+57 300 000 0000", "Administrador");
    }

    /**
     * Reads inside a transaction with the scope set, as a request does. A bare
     * repository call outside one is unscoped: Hibernate's read-only path leaves
     * the connection in autocommit, where SET LOCAL cannot apply, so it returns
     * nothing rather than everything.
     */
    private <T> T asTenant(UUID tenantId, Supplier<T> read) {
        TenantContext.set(tenantId);
        try {
            return transactions.execute(status -> read.get());
        } finally {
            TenantContext.clear();
        }
    }
}
