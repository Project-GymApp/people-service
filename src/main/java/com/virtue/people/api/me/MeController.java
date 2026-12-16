package com.virtue.people.api.me;

import com.virtue.people.api.error.ApiException;
import com.virtue.people.api.error.ErrorTypes;
import com.virtue.people.domain.client.ClientDetail;
import com.virtue.people.domain.client.ClientService;
import com.virtue.people.domain.field.PersonField;
import com.virtue.people.domain.field.PersonFieldService;
import com.virtue.people.domain.person.ActivationStatus;
import com.virtue.people.security.CurrentActor;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * A client's own profile (013 FR-020). Only a client session reaches it (see
 * SecurityConfig), and the client is the one the token names, never one the
 * caller supplies.
 */
@RestController
@RequestMapping("/api/v1/me")
public class MeController {

    private final ClientService clients;
    private final PersonFieldService fields;

    public MeController(ClientService clients, PersonFieldService fields) {
        this.clients = clients;
        this.fields = fields;
    }

    @GetMapping("/profile")
    public Profile profile() {
        UUID clientId = CurrentActor.clientId().orElseThrow();
        ClientDetail c = clients.find(clientId);
        // The gym's fields the client answered, by their label, in the gym's order.
        List<Field> answered = fields.list(ActivationStatus.ACTIVE).stream()
                .filter(PersonField::isVisible)
                .filter(f -> !c.customFields().getOrDefault(f.getName(), "").isBlank())
                .map(f -> new Field(f.getLabel(), c.customFields().get(f.getName())))
                .toList();
        return new Profile(c.firstName(), c.lastName(), c.documentType(), c.documentNumber(),
                c.email(), c.phone(), c.mainBranchId(), answered);
    }

    /**
     * The phone is the only thing a client changes here (FR-026); the email goes through Auth's
     * confirmation. Any other field, even one the staff may edit, is refused rather than ignored.
     */
    @PatchMapping("/profile")
    public Profile changePhone(@RequestBody Map<String, Object> body) {
        if (!body.keySet().equals(java.util.Set.of("phone")) || !(body.get("phone") instanceof String phone)
                || phone.isBlank() || phone.length() > 40) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ErrorTypes.VALIDATION_FAILED, "Validation failed",
                    "Only a phone of at most 40 characters can be changed here.");
        }
        clients.changeOwnContact(CurrentActor.clientId().orElseThrow(), null, phone.strip());
        return profile();
    }

    /** Branch by id only: the client area names it from the membership's branches. */
    public record Profile(String firstName, String lastName, String documentType,
            String documentNumber, String email, String phone, UUID mainBranchId,
            List<Field> fields) {
    }

    public record Field(String label, String value) {
    }
}
