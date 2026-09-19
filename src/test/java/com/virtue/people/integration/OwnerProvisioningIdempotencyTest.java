package com.virtue.people.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.virtue.people.domain.person.OwnerProvisioningService;
import com.virtue.people.domain.person.OwnerProvisioningService.OwnerDetails;
import com.virtue.people.domain.person.OwnerProvisioningService.ProvisionedOwner;
import com.virtue.people.events.OutboxRepository;
import com.virtue.people.security.TenantContext;
import com.virtue.people.support.IntegrationTestBase;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * A retry must complete the sequence, not start a second one (spec FR-053).
 *
 * <p>Idempotency rests on the person's natural key within the tenant rather than
 * an idempotency-key table: the data already answers the question such a table
 * would duplicate, and a key table would be a second source of truth about
 * whether the gym has an owner.
 */
class OwnerProvisioningIdempotencyTest extends IntegrationTestBase {

    @Autowired
    private OwnerProvisioningService provisioning;

    @Autowired
    private OutboxRepository outbox;

    @Autowired
    private TransactionTemplate transactions;

    @AfterEach
    void clearScope() {
        TenantContext.clear();
    }

    @Test
    @DisplayName("repeating the call returns the original owner and creates nothing new")
    void repeatedCallIsANoOp() {
        UUID tenantId = UUID.randomUUID();
        OwnerDetails details = details();

        ProvisionedOwner first = provisioning.provisionOwner(tenantId, details);
        ProvisionedOwner second = provisioning.provisionOwner(tenantId, details);

        assertThat(second.userId()).isEqualTo(first.userId());
        assertThat(second.staffId()).isEqualTo(first.staffId());
        assertThat(second.positionId()).isEqualTo(first.positionId());
        assertThat(second.created()).as("the retry created nothing").isFalse();
    }

    @Test
    @DisplayName("a retry publishes no second registration event")
    void retryDoesNotDuplicateTheEvent() {
        UUID tenantId = UUID.randomUUID();
        OwnerDetails details = details();

        provisioning.provisionOwner(tenantId, details);
        provisioning.provisionOwner(tenantId, details);

        long events = transactions.execute(status -> outbox.findAll().stream()
                .filter(record -> tenantId.equals(record.getTenantId()))
                .count());

        // Consumers deduplicate on the event id, but publishing the same fact
        // twice would still put two "employee registered" lines in the gym's
        // audit trail for one employee.
        assertThat(events).isEqualTo(1);
    }

    @Test
    @DisplayName("the same person is recognised by document when the email differs")
    void recognisesTheSamePersonByDocument() {
        UUID tenantId = UUID.randomUUID();
        OwnerDetails first = details();

        ProvisionedOwner original = provisioning.provisionOwner(tenantId, first);

        OwnerDetails sameDocument = new OwnerDetails(first.documentType(), first.documentNumber(),
                first.firstName(), first.lastName(), null, null,
                null, first.phone(), first.positionName());
        ProvisionedOwner retry = provisioning.provisionOwner(tenantId, sameDocument);

        assertThat(retry.userId()).isEqualTo(original.userId());
        assertThat(retry.created()).isFalse();
    }

    private OwnerDetails details() {
        return new OwnerDetails("CC", "DOC-" + UUID.randomUUID(), "Ana", "Ruiz", null, null,
                "ana-" + UUID.randomUUID() + "@northgym.com", "+57 300 000 0000", "Administrador");
    }
}
