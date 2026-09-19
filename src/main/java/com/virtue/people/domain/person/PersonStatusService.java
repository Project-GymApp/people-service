package com.virtue.people.domain.person;

import com.virtue.people.api.error.ApiException;
import com.virtue.people.domain.client.Client;
import com.virtue.people.domain.client.ClientRepository;
import com.virtue.people.domain.staff.Staff;
import com.virtue.people.domain.staff.StaffRepository;
import com.virtue.people.security.TenantContext;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Clarification C2, as a rule rather than as a database constraint.
 *
 * <p>Deactivating a person deactivates both profiles, and no profile may be
 * active under an inactive person (spec FR-009). The database holds the same
 * invariant in a deferred constraint trigger, but that is the backstop for the
 * path nobody remembered — the rule itself lives here, where it can explain
 * itself and publish what it did.
 *
 * <h2>Why reactivation cascades to nothing</h2>
 * A person who returns as a member must not silently regain employment, and with
 * it access to Virtue (spec FR-009b). Each profile is reactivated deliberately,
 * by someone who meant to.
 */
@Service
public class PersonStatusService {

    private final PersonRepository people;
    private final ClientRepository clients;
    private final StaffRepository staff;
    private final PersonEvents events;

    public PersonStatusService(PersonRepository people, ClientRepository clients,
            StaffRepository staff, PersonEvents events) {
        this.people = people;
        this.clients = clients;
        this.staff = staff;
        this.events = events;
    }

    @Transactional
    public void deactivate(UUID userId) {
        UUID tenantId = TenantContext.require();
        Person person = require(userId, tenantId);
        if (!person.isActive()) {
            return;
        }

        // Both profiles first, then the person: the deferred trigger checks at
        // commit, so the order is a matter of reading well rather than of
        // passing. Each deactivation is published, because Auth learns that
        // someone lost access from the employee event and nowhere else.
        Optional<Client> clientProfile = clients.findByUserIdAndTenantId(userId, tenantId);
        clientProfile.filter(Client::isActive).ifPresent(client -> {
            client.deactivate();
            events.clientDeactivated(client.getId());
        });

        Optional<Staff> staffProfile = staff.findByUserIdAndTenantId(userId, tenantId);
        staffProfile.filter(Staff::isActive).ifPresent(profile -> {
            profile.deactivate();
            events.staffDeactivated(profile.getId());
        });

        person.deactivate();
    }

    /** The person only. Their profiles stay as they were (spec FR-009b). */
    @Transactional
    public void activate(UUID userId) {
        Person person = require(userId, TenantContext.require());
        person.activate();
    }

    private Person require(UUID userId, UUID tenantId) {
        return people.findByIdAndTenantId(userId, tenantId)
                .orElseThrow(() -> ApiException.notFound("That person"));
    }
}
