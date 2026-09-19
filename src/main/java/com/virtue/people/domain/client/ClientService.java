package com.virtue.people.domain.client;

import com.virtue.people.api.error.ApiException;
import com.virtue.people.domain.person.Person;
import com.virtue.people.domain.person.PersonEvents;
import com.virtue.people.domain.person.PersonRepository;
import com.virtue.people.domain.person.PersonUniqueness;
import com.virtue.people.security.TenantContext;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Registering and managing the gym's members: the highest-volume operation in
 * Virtue and the reason the product exists.
 *
 * <p>Nothing here deletes. A client who leaves is deactivated and keeps every
 * detail recorded about them (Constitution VII), and the database withholds the
 * DELETE privilege so that stays true even if this class is wrong.
 */
@Service
public class ClientService {

    private final PersonRepository people;
    private final ClientRepository clients;
    private final PersonEvents events;

    public ClientService(PersonRepository people, ClientRepository clients, PersonEvents events) {
        this.people = people;
        this.clients = clients;
        this.events = events;
    }

    /**
     * Registers a person as a client, or gives an existing person the client
     * profile they do not have yet (spec FR-006). A trainer who joins the gym she
     * works in is one person with two roles, not two records.
     *
     * <p>The main branch must already have been validated by the caller: this
     * runs in a transaction, and a cross-service call inside one would hold a
     * database lock open across the network (spec FR-105).
     */
    @Transactional
    public Registration register(NewClient details, UUID validatedBranchId) {
        UUID tenantId = TenantContext.require();

        Person person = findExisting(tenantId, details)
                .orElseGet(() -> savePerson(Person.register(tenantId,
                        details.documentType(), details.documentNumber(),
                        details.firstName(), details.lastName(), details.birthDate(),
                        details.gender(), details.email(), details.phone(),
                        details.address(), details.city())));

        if (clients.existsByUserIdAndTenantId(person.getId(), tenantId)) {
            throw ApiException.conflict(
                    com.virtue.people.api.error.ErrorTypes.PROFILE_ALREADY_EXISTS,
                    "Already registered", "That person is already a client of this gym.");
        }

        Client client;
        try {
            client = clients.saveAndFlush(Client.register(tenantId, person.getId(),
                    validatedBranchId, details.emergencyContactName(),
                    details.emergencyContactPhone(), details.notes()));
        } catch (DataIntegrityViolationException e) {
            throw PersonUniqueness.translate(e);
        }

        events.clientRegistered(client.getId(), person.getId(), person.displayName(),
                validatedBranchId);
        return new Registration(client.getId(), person.getId(), client.getRegistrationDate());
    }

    @Transactional
    public void update(UUID clientId, ClientChanges changes) {
        Client client = require(clientId);
        Person person = requirePerson(client.getUserId());

        List<String> changed = new ArrayList<>();
        if (changes.touchesPerson()) {
            try {
                person.update(changes.documentType(), changes.documentNumber(),
                        changes.firstName(), changes.lastName(), changes.birthDate(),
                        changes.gender(), changes.email(), changes.phone(),
                        changes.address(), changes.city());
                people.flush();
            } catch (DataIntegrityViolationException e) {
                throw PersonUniqueness.translate(e);
            }
            changed.add("person");
        }
        if (changes.touchesProfile()) {
            client.update(changes.emergencyContactName(), changes.emergencyContactPhone(),
                    changes.notes());
            changed.add("profile");
        }

        if (!changed.isEmpty()) {
            events.clientUpdated(client.getId(), changed);
        }
    }

    @Transactional
    public void deactivate(UUID clientId) {
        Client client = require(clientId);
        if (!client.isActive()) {
            return;
        }
        client.deactivate();
        // The fate of an active membership is Membership and Billing's to decide
        // when it exists; this service publishes the fact and touches nothing
        // that is not its own (spec FR-014).
        events.clientDeactivated(client.getId());
    }

    @Transactional
    public void activate(UUID clientId) {
        Client client = require(clientId);
        Person person = requirePerson(client.getUserId());
        if (!person.isActive()) {
            // The database would refuse this at commit; refusing here says why.
            throw ApiException.ruleViolated(
                    "That person is inactive. Reactivate the person before their profile.");
        }
        client.activate();
        events.clientUpdated(client.getId(), List.of("status"));
    }

    @Transactional(readOnly = true)
    public ClientDetail find(UUID clientId) {
        Client client = require(clientId);
        Person person = requirePerson(client.getUserId());
        return ClientDetail.of(client, person);
    }

    Client require(UUID clientId) {
        return clients.findByIdAndTenantId(clientId, TenantContext.require())
                .orElseThrow(() -> ApiException.notFound("That client"));
    }

    private Person requirePerson(UUID userId) {
        return people.findByIdAndTenantId(userId, TenantContext.require())
                .orElseThrow(() -> ApiException.notFound("That person"));
    }

    private Person savePerson(Person person) {
        try {
            return people.saveAndFlush(person);
        } catch (DataIntegrityViolationException e) {
            throw PersonUniqueness.translate(e);
        }
    }

    private Optional<Person> findExisting(UUID tenantId, NewClient details) {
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

    public record NewClient(
            String documentType,
            String documentNumber,
            String firstName,
            String lastName,
            LocalDate birthDate,
            String gender,
            String email,
            String phone,
            String address,
            String city,
            String emergencyContactName,
            String emergencyContactPhone,
            String notes) {
    }

    public record ClientChanges(
            String documentType,
            String documentNumber,
            String firstName,
            String lastName,
            LocalDate birthDate,
            String gender,
            String email,
            String phone,
            String address,
            String city,
            String emergencyContactName,
            String emergencyContactPhone,
            String notes) {

        boolean touchesPerson() {
            return documentType != null || documentNumber != null || firstName != null
                    || lastName != null || birthDate != null || gender != null || email != null
                    || phone != null || address != null || city != null;
        }

        boolean touchesProfile() {
            return emergencyContactName != null || emergencyContactPhone != null || notes != null;
        }
    }

    public record Registration(UUID clientId, UUID userId, LocalDate registrationDate) {
    }
}
