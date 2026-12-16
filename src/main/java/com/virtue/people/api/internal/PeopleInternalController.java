package com.virtue.people.api.internal;

import com.virtue.people.api.error.ApiException;
import com.virtue.people.api.error.ErrorTypes;
import com.virtue.people.domain.client.ClientService;
import com.virtue.people.domain.person.PeopleDirectory;
import com.virtue.people.domain.person.PeopleDirectory.BulkSummaries;
import com.virtue.people.domain.person.PeopleDirectory.ClientLoginAddress;
import com.virtue.people.domain.person.PeopleDirectory.LoginIdentity;
import com.virtue.people.domain.person.PeopleDirectory.PersonSummary;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * What other services may learn about a person.
 *
 * <p>Private network only, never through the client-facing gateway. Each call
 * names its tenant explicitly: login resolution in its body, because Auth has no
 * session yet when it asks, and the others in {@code X-Virtue-Tenant-Id}.
 */
@RestController
@RequestMapping("/internal/v1")
public class PeopleInternalController {

    /** The published batch limit; Reporting pages rather than asking for more. */
    private static final int MAX_IDENTIFIERS = 500;

    private final PeopleDirectory directory;
    private final ClientService clients;

    public PeopleInternalController(PeopleDirectory directory, ClientService clients) {
        this.directory = directory;
        this.clients = clients;
    }

    /**
     * Resolves a login identifier.
     *
     * <p>Always 200, whether or not anyone holds that identifier. Auth turns both
     * a {@code found: false} and a failed password check into the same "invalid
     * credentials", so this endpoint cannot be used to enumerate accounts.
     *
     * <p>Counting and throttling attempts belongs to Auth, which owns the
     * counters; doing it here as well would rate-limit the wrong thing.
     */
    @PostMapping("/people/resolve-login")
    public LoginIdentity resolveLogin(@Valid @RequestBody ResolveLoginRequest request) {
        return directory.resolveLogin(request.tenantId(), request.email());
    }

    /** 013 C35: Auth only. 404 for an unknown client or another gym's. */
    @GetMapping("/clients/{clientId}/email")
    public ClientLoginAddress clientLoginAddress(@PathVariable UUID clientId) {
        return directory.clientLoginAddress(clientId);
    }

    /** 013 C36: Auth only, when the client followed the link sent to the new address. */
    @PutMapping("/clients/{clientId}/email")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void setClientEmail(@PathVariable UUID clientId, @Valid @RequestBody ClientEmail request) {
        clients.changeOwnContact(clientId, request.email(), null);
    }

    public record ClientEmail(@NotBlank @Email String email) {
    }

    @GetMapping("/clients/{clientId}/summary")
    public PersonSummary clientSummary(@PathVariable UUID clientId) {
        return directory.clientSummary(clientId);
    }

    @GetMapping("/staff/{staffId}/summary")
    public PersonSummary staffSummary(@PathVariable UUID staffId) {
        return directory.staffSummary(staffId);
    }

    @PostMapping("/people/summaries")
    public BulkSummaries summaries(@RequestBody BulkSummariesRequest request) {
        int asked = size(request.clientIds()) + size(request.staffIds());
        if (asked > MAX_IDENTIFIERS) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, ErrorTypes.VALIDATION_FAILED,
                    "Too many identifiers",
                    "At most " + MAX_IDENTIFIERS + " identifiers may be requested at once.");
        }
        return directory.summaries(request.clientIds(), request.staffIds());
    }

    /**
     * The gym's clients for a report, by name, paged. Only what a report shows:
     * no document, contact, birth date or custom field.
     */
    @GetMapping("/clients")
    public PeopleDirectory.ClientPage clients(
            @org.springframework.web.bind.annotation.RequestParam(required = false) String status,
            @org.springframework.web.bind.annotation.RequestParam(required = false) UUID mainBranchId,
            @org.springframework.web.bind.annotation.RequestParam(defaultValue = "50") int limit,
            @org.springframework.web.bind.annotation.RequestParam(required = false) String cursor) {
        if (limit < 1 || limit > 200) {
            throw badRequest("limit");
        }
        int offset;
        try {
            offset = cursor == null ? 0 : Integer.parseInt(cursor);
        } catch (NumberFormatException e) {
            throw badRequest("cursor");
        }
        if (offset < 0) {
            throw badRequest("cursor");
        }
        com.virtue.people.domain.person.ActivationStatus wanted;
        try {
            wanted = status == null ? null : com.virtue.people.domain.person.ActivationStatus.valueOf(status);
        } catch (IllegalArgumentException e) {
            throw badRequest("status");
        }
        return directory.clientList(wanted, mainBranchId, offset, limit);
    }

    /** Client counts by status, by main branch ({@code groupBy=mainBranch}) or for the gym. */
    @GetMapping("/clients/counts")
    public PeopleDirectory.ClientCounts clientCounts(
            @org.springframework.web.bind.annotation.RequestParam(defaultValue = "none") String groupBy) {
        if (!groupBy.equals("none") && !groupBy.equals("mainBranch")) {
            throw badRequest("groupBy");
        }
        return directory.clientCounts(groupBy.equals("mainBranch"));
    }

    private ApiException badRequest(String field) {
        return new ApiException(HttpStatus.BAD_REQUEST, ErrorTypes.VALIDATION_FAILED, "Malformed request",
                "The '" + field + "' parameter is not valid.");
    }

    private int size(List<UUID> ids) {
        return ids == null ? 0 : ids.size();
    }

    public record ResolveLoginRequest(@NotNull UUID tenantId, @NotBlank String email) {
    }

    public record BulkSummariesRequest(List<UUID> clientIds, List<UUID> staffIds) {
    }
}
