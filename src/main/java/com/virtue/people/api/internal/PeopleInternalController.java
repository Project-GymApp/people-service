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

@RestController
@RequestMapping("/internal/v1")
public class PeopleInternalController {

    private static final int MAX_IDENTIFIERS = 500;

    private final PeopleDirectory directory;
    private final ClientService clients;

    public PeopleInternalController(PeopleDirectory directory, ClientService clients) {
        this.directory = directory;
        this.clients = clients;
    }

    @PostMapping("/people/resolve-login")
    public LoginIdentity resolveLogin(@Valid @RequestBody ResolveLoginRequest request) {
        return directory.resolveLogin(request.tenantId(), request.email());
    }

    @GetMapping("/clients/{clientId}/email")
    public ClientLoginAddress clientLoginAddress(@PathVariable UUID clientId) {
        return directory.clientLoginAddress(clientId);
    }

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
