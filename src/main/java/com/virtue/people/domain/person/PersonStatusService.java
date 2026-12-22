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
