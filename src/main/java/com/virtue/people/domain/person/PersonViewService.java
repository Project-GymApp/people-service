package com.virtue.people.domain.person;

import com.virtue.people.api.error.ApiException;
import com.virtue.people.domain.client.Client;
import com.virtue.people.domain.client.ClientRepository;
import com.virtue.people.domain.field.PersonFieldService;
import com.virtue.people.domain.person.PersonView.Profile;
import com.virtue.people.domain.staff.Staff;
import com.virtue.people.domain.staff.StaffRepository;
import com.virtue.people.security.TenantContext;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Reads a person together with whichever profiles they hold. */
@Service
public class PersonViewService {

    private final PersonRepository people;
    private final ClientRepository clients;
    private final StaffRepository staff;
    private final PersonFieldService fields;

    public PersonViewService(PersonRepository people, ClientRepository clients,
            StaffRepository staff, PersonFieldService fields) {
        this.people = people;
        this.clients = clients;
        this.staff = staff;
        this.fields = fields;
    }

    @Transactional(readOnly = true)
    public PersonView find(UUID userId) {
        UUID tenantId = TenantContext.require();
        Person person = people.findByIdAndTenantId(userId, tenantId)
                .orElseThrow(() -> ApiException.notFound("That person"));

        Profile clientProfile = clients.findByUserIdAndTenantId(userId, tenantId)
                .map(PersonViewService::asProfile)
                .orElse(null);
        Profile staffProfile = staff.findByUserIdAndTenantId(userId, tenantId)
                .map(PersonViewService::asProfile)
                .orElse(null);

        return new PersonView(person.getId(), person.getDocumentType(), person.getDocumentNumber(),
                person.getFirstName(), person.getLastName(), person.getBirthDate(),
                person.getGender(), person.getEmail(), person.getPhone(), person.getAddress(),
                person.getCity(), person.getStatus(), clientProfile, staffProfile,
                fields.valuesFor(userId));
    }

    private static Profile asProfile(Client client) {
        return new Profile(client.getId(), client.getStatus(), client.getMainBranchId());
    }

    private static Profile asProfile(Staff profile) {
        return new Profile(profile.getId(), profile.getStatus(), profile.getMainBranchId());
    }
}
