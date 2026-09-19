package com.virtue.people.api.internal;

import com.virtue.people.api.error.ApiException;
import com.virtue.people.api.error.ErrorTypes;
import com.virtue.people.domain.person.PeopleDirectory;
import com.virtue.people.domain.person.PeopleDirectory.BulkSummaries;
import com.virtue.people.domain.person.PeopleDirectory.LoginIdentity;
import com.virtue.people.domain.person.PeopleDirectory.PersonSummary;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Contracts C1, C2 and C3 — what other services may learn about a person.
 *
 * <p>Private network only, never through the client-facing gateway. Each call
 * names its tenant explicitly: C1 in its body, because Auth has no session yet
 * when it asks, and the others in {@code X-Virtue-Tenant-Id} (research R-006).
 */
@RestController
@RequestMapping("/internal/v1")
public class PeopleInternalController {

    /** Matches contract C3; Reporting pages rather than asking for more. */
    private static final int MAX_IDENTIFIERS = 500;

    private final PeopleDirectory directory;

    public PeopleInternalController(PeopleDirectory directory) {
        this.directory = directory;
    }

    /**
     * C1 — resolve a login identifier.
     *
     * <p>Always 200, whether or not anyone holds that identifier. Auth turns both
     * a {@code found: false} and a failed password check into the same "invalid
     * credentials", so this contract cannot be used to enumerate accounts
     * (spec FR-091, SC-012).
     *
     * <p>Counting and throttling attempts belongs to Auth, which owns the
     * counters; doing it here as well would rate-limit the wrong thing.
     */
    @PostMapping("/people/resolve-login")
    public LoginIdentity resolveLogin(@Valid @RequestBody ResolveLoginRequest request) {
        return directory.resolveLogin(request.tenantId(), request.email());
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

    private int size(List<UUID> ids) {
        return ids == null ? 0 : ids.size();
    }

    public record ResolveLoginRequest(@NotNull UUID tenantId, @NotBlank String email) {
    }

    public record BulkSummariesRequest(List<UUID> clientIds, List<UUID> staffIds) {
    }
}
