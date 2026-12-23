package com.virtue.people.domain.registration;

import com.virtue.people.api.error.ApiException;
import com.virtue.people.domain.client.Client;
import com.virtue.people.domain.client.ClientRepository;
import com.virtue.people.domain.client.ClientService;
import com.virtue.people.domain.field.PersonFieldService;
import com.virtue.people.domain.person.Person;
import com.virtue.people.domain.person.PersonRepository;
import com.virtue.people.security.TenantContext;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class RegistrationConfirmation {

    private static final int ATTEMPTS = 3;

    private final RegistrationRepository registrations;
    private final PersonRepository people;
    private final ClientRepository clients;
    private final ClientService clientService;
    private final PersonFieldService fields;
    private final TransactionTemplate transactions;

    RegistrationConfirmation(RegistrationRepository registrations, PersonRepository people,
            ClientRepository clients, ClientService clientService, PersonFieldService fields,
            TransactionTemplate transactions) {
        this.registrations = registrations;
        this.people = people;
        this.clients = clients;
        this.clientService = clientService;
        this.fields = fields;
        this.transactions = transactions;
    }

    public enum Known {
        NEW,
        CLIENT,
        STAFF
    }

    public record Opened(Known person, UUID userId, String firstName, String lastName, String email) {
    }

    public record Confirmed(UUID userId, UUID clientId, String email, UUID planId, UUID branchId) {
    }

    @Transactional(readOnly = true)
    public Opened resolve(String link) {
        UUID tenantId = TenantContext.require();
        Registration registration = registrations
                .findByTenantIdAndLinkHash(tenantId, new OneUseCode(link).fingerprint())
                .filter(r -> r.isWaiting(RegistrationService.now()))
                .orElseThrow(RegistrationConfirmation::unknown);
        Optional<Person> known = holder(tenantId, registration);
        if (known.isEmpty()) {
            return new Opened(Known.NEW, null, registration.getFirstName(), registration.getLastName(),
                    registration.getEmail());
        }
        Person person = known.get();
        boolean isClient = activeClient(tenantId, person).isPresent();
        return new Opened(isClient ? Known.CLIENT : Known.STAFF, person.getId(), person.getFirstName(),
                person.getLastName(), person.getEmail());
    }

    public Confirmed confirm(String link) {
        for (int attempt = 1; ; attempt++) {
            try {
                return transactions.execute(status -> confirmOnce(link));
            } catch (DataIntegrityViolationException e) {
                if (attempt == ATTEMPTS) {
                    throw e;
                }
            }
        }
    }

    private Confirmed confirmOnce(String link) {
        UUID tenantId = TenantContext.require();
        Instant now = RegistrationService.now();
        Registration registration = registrations.lockByLinkHash(tenantId, new OneUseCode(link).fingerprint())
                .filter(r -> r.isWaiting(now) || r.isRepeatable(now))
                .orElseThrow(RegistrationConfirmation::unknown);
        if (registration.isRepeatable(now)) {
            Client client = clients.findByIdAndTenantId(registration.getClientId(), tenantId)
                    .filter(Client::isActive)
                    .orElseThrow(RegistrationConfirmation::unknown);
            Person person = people.findByIdAndTenantId(client.getUserId(), tenantId).orElseThrow();
            return confirmed(registration, client, person);
        }

        Optional<Person> known = holder(tenantId, registration);
        if (known.isPresent()) {
            Person person = known.get();
            return finish(registration, person, activeClient(tenantId, person)
                    .orElseGet(() -> clientService.registerThemself(person, accepted(registration, null))), now);
        }
        UUID documentHolder = people.findByTenantAndDocument(tenantId, registration.getDocumentType(),
                registration.getDocumentNumber()).map(Person::getId).orElse(null);
        Person person = people.saveAndFlush(Person.register(tenantId,
                documentHolder == null ? registration.getDocumentType() : null,
                documentHolder == null ? registration.getDocumentNumber() : null,
                registration.getFirstName(), registration.getLastName(), registration.getBirthDate(), null,
                registration.getEmail(), registration.getPhone(), null, null));
        Client client = clientService.registerThemself(person, accepted(registration, documentHolder));
        fields.recordAccepted(person.getId(), registration.getFields());
        return finish(registration, person, client, now);
    }

    private static Confirmed finish(Registration registration, Person person, Client client, Instant now) {
        Confirmed answer = confirmed(registration, client, person);
        registration.confirm(client.getId(), now);
        return answer;
    }

    private Optional<Person> holder(UUID tenantId, Registration registration) {
        Optional<Person> known = people.findByTenantAndEmail(tenantId, registration.getEmail());
        if (known.isPresent() && !known.get().isActive()) {
            throw unknown();
        }
        return known;
    }

    private Optional<Client> activeClient(UUID tenantId, Person person) {
        Optional<Client> client = clients.findByUserIdAndTenantId(person.getId(), tenantId);
        if (client.isPresent() && !client.get().isActive()) {
            throw unknown();
        }
        return client;
    }

    private static ClientService.Accepted accepted(Registration registration, UUID documentHolder) {
        return new ClientService.Accepted(registration.getBranchId(), registration.getPrivacyVersion(),
                registration.getPrivacyAcceptedAt(), documentHolder);
    }

    private static Confirmed confirmed(Registration registration, Client client, Person person) {
        return new Confirmed(person.getId(), client.getId(), person.getEmail(), registration.getPlanId(),
                registration.getBranchId());
    }

    private static ApiException unknown() {
        return ApiException.notFound("That registration");
    }
}
