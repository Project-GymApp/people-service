package com.virtue.people.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.virtue.people.domain.person.OwnerProvisioningService;
import com.virtue.people.domain.person.OwnerProvisioningService.OwnerDetails;
import com.virtue.people.domain.person.OwnerProvisioningService.ProvisionedOwner;
import com.virtue.people.domain.person.Person;
import com.virtue.people.domain.person.PersonRepository;
import com.virtue.people.domain.position.Position;
import com.virtue.people.domain.position.PositionRepository;
import com.virtue.people.domain.staff.StaffRepository;
import com.virtue.people.persistence.TenantScope;
import com.virtue.people.security.TenantContext;
import com.virtue.people.support.IntegrationTestBase;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Supplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Provisioning is a sequence of idempotent steps, not a transaction across
 * services. There is no rollback and no compensating saga: an interrupted
 * sequence leaves an unusable tenant, and a retry resumes from wherever it
 * stopped (001 FR-217, spec SC-008).
 *
 * <p>The interruptions here are simulated by leaving the world in each state a
 * crash could leave it in, then calling the operation again.
 */
class OwnerProvisioningResumeTest extends IntegrationTestBase {

    @Autowired
    private OwnerProvisioningService provisioning;

    @Autowired
    private PersonRepository people;

    @Autowired
    private PositionRepository positions;

    @Autowired
    private StaffRepository staff;

    @Autowired
    private TenantScope tenantScope;

    @Autowired
    private TransactionTemplate transactions;

    @AfterEach
    void clearScope() {
        TenantContext.clear();
    }

    @Test
    @DisplayName("interrupted after the job title: resumes without a second title")
    void resumesAfterJobTitleCreated() {
        UUID tenantId = UUID.randomUUID();

        UUID existingPosition = transactions.execute(status -> {
            tenantScope.adopt(tenantId);
            return positions.save(Position.create(tenantId, "Administrador", null, null)).getId();
        });

        ProvisionedOwner owner = provisioning.provisionOwner(tenantId, details());

        assertThat(owner.positionId()).isEqualTo(existingPosition);
        assertThat(owner.created()).isTrue();
        assertThat(countPositions(tenantId)).isEqualTo(1);
    }

    @Test
    @DisplayName("interrupted after the person: resumes by giving them the employee profile")
    void resumesAfterPersonCreated() {
        UUID tenantId = UUID.randomUUID();
        OwnerDetails details = details();

        UUID existingPerson = transactions.execute(status -> {
            tenantScope.adopt(tenantId);
            return people.save(Person.register(tenantId, details.documentType(),
                    details.documentNumber(), details.firstName(), details.lastName(),
                    null, null, details.email(), details.phone(), null, null)).getId();
        });

        ProvisionedOwner owner = provisioning.provisionOwner(tenantId, details);

        assertThat(owner.userId()).as("the same person, not a second one").isEqualTo(existingPerson);
        assertThat(owner.created()).isTrue();
        asTenant(tenantId, () -> {
            assertThat(staff.findByUserIdAndTenantId(existingPerson, tenantId)).isPresent();
            return null;
        });
    }

    @Test
    @DisplayName("two concurrent attempts produce exactly one owner")
    void concurrentAttemptsProduceOneOwner() throws Exception {
        UUID tenantId = UUID.randomUUID();
        OwnerDetails details = details();

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Callable<ProvisionedOwner> attempt =
                    () -> provisioning.provisionOwner(tenantId, details);
            List<Future<ProvisionedOwner>> results = pool.invokeAll(List.of(attempt, attempt));

            int succeeded = 0;
            for (Future<ProvisionedOwner> result : results) {
                try {
                    result.get();
                    succeeded++;
                } catch (Exception e) {
                    // One attempt losing the race to the unique index is the
                    // correct outcome; what matters is what the gym is left with.
                }
            }
            assertThat(succeeded).isPositive();
        } finally {
            pool.shutdownNow();
        }

        assertThat(countPeople(tenantId)).isEqualTo(1);
        assertThat(countPositions(tenantId)).isEqualTo(1);
    }

    private long countPeople(UUID tenantId) {
        return asTenant(tenantId, () -> people.findAll().stream()
                .filter(person -> tenantId.equals(person.getTenantId()))
                .count());
    }

    private long countPositions(UUID tenantId) {
        return asTenant(tenantId, () -> (long) positions.findByTenantIdOrderByNameAsc(tenantId).size());
    }

    private OwnerDetails details() {
        return new OwnerDetails("CC", "DOC-" + UUID.randomUUID(), "Ana", "Ruiz", null, null,
                "ana-" + UUID.randomUUID() + "@northgym.com", "+57 300 000 0000", "Administrador");
    }

    private <T> T asTenant(UUID tenantId, Supplier<T> read) {
        TenantContext.set(tenantId);
        try {
            return transactions.execute(status -> read.get());
        } finally {
            TenantContext.clear();
        }
    }
}
