package com.virtue.people.api.client;

import com.virtue.people.api.paging.Page;
import com.virtue.people.api.paging.PageRequest;
import com.virtue.people.domain.client.ClientDetail;
import com.virtue.people.domain.client.ClientSearchService;
import com.virtue.people.domain.client.ClientSearchService.ClientSummary;
import com.virtue.people.domain.client.ClientSearchService.Filters;
import com.virtue.people.domain.client.ClientService;
import com.virtue.people.domain.client.ClientService.ClientChanges;
import com.virtue.people.domain.client.ClientService.NewClient;
import com.virtue.people.domain.client.ClientService.Registration;
import com.virtue.people.domain.field.PersonFieldService;
import com.virtue.people.domain.person.ActivationStatus;
import com.virtue.people.domain.person.MainBranchService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * The gym's members.
 *
 * <p>Every operation checks its own permission here, on this service's own
 * authority, having verified the token locally. No edge or gateway is trusted to
 * have checked first, and there is no delete anywhere
 * on this surface.
 */
@RestController
@RequestMapping("/api/v1/clients")
public class ClientController {

    private final ClientService clients;
    private final ClientSearchService search;
    private final MainBranchService mainBranch;
    private final PersonFieldService fields;

    public ClientController(ClientService clients, ClientSearchService search,
            MainBranchService mainBranch, PersonFieldService fields) {
        this.clients = clients;
        this.search = search;
        this.mainBranch = mainBranch;
        this.fields = fields;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('clients.create')")
    public Registration register(@Valid @RequestBody RegisterClientRequest request) {
        // Validated before the transaction opens: a cross-service call inside one
        // would hold a database lock open across the network.
        UUID branchId = mainBranch.validate(request.mainBranchId());

        Registration registration = clients.register(new NewClient(request.documentType(), request.documentNumber(),
                request.firstName(), request.lastName(), request.birthDate(), request.gender(),
                request.email(), request.phone(), request.address(), request.city(),
                request.emergencyContactName(), request.emergencyContactPhone(), request.notes()),
                branchId);

        // Required fields are enforced at registration, which is the operation
        // that presents them — people registered before a field became required
        // stay valid.
        fields.record(registration.userId(), request.customFields(), true);
        return registration;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('clients.read')")
    public Page<ClientSummary> search(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String document,
            @RequestParam(required = false) String email,
            @RequestParam(required = false) ActivationStatus status,
            @RequestParam(required = false) UUID branchId,
            @RequestParam(required = false) Integer limit,
            @RequestParam(required = false) String cursor) {
        PageRequest page = PageRequest.of(limit, cursor);
        ClientSearchService.Found found = search.search(new Filters(q, document, email, status, branchId),
                page.after().orElse(null), page.limit());
        return found.nextAfter() == null
                ? Page.last(found.items())
                : Page.of(found.items(), PageRequest.encode(found.nextAfter()));
    }

    @GetMapping("/{clientId}")
    @PreAuthorize("hasAuthority('clients.read')")
    public ClientDetail find(@PathVariable UUID clientId) {
        return clients.find(clientId);
    }

    @PatchMapping("/{clientId}")
    @PreAuthorize("hasAuthority('clients.update')")
    public ClientDetail update(@PathVariable UUID clientId,
            @RequestBody UpdateClientRequest request) {
        clients.update(clientId, new ClientChanges(request.documentType(), request.documentNumber(),
                request.firstName(), request.lastName(), request.birthDate(), request.gender(),
                request.email(), request.phone(), request.address(), request.city(),
                request.emergencyContactName(), request.emergencyContactPhone(), request.notes()));
        fields.record(clients.find(clientId).userId(), request.customFields(), false);
        return clients.find(clientId);
    }

    /** Deactivation, never deletion: the gym's history of a member is the point. */
    @PostMapping("/{clientId}/deactivate")
    @PreAuthorize("hasAuthority('clients.update')")
    public ClientDetail deactivate(@PathVariable UUID clientId) {
        clients.deactivate(clientId);
        return clients.find(clientId);
    }

    @PostMapping("/{clientId}/activate")
    @PreAuthorize("hasAuthority('clients.update')")
    public ClientDetail activate(@PathVariable UUID clientId) {
        clients.activate(clientId);
        return clients.find(clientId);
    }

    @PutMapping("/{clientId}/main-branch")
    @PreAuthorize("hasAuthority('clients.update')")
    public ClientDetail assignMainBranch(@PathVariable UUID clientId,
            @Valid @RequestBody MainBranchRequest request) {
        UUID branchId = mainBranch.validate(request.branchId());
        mainBranch.assignToClient(clientId, branchId);
        return clients.find(clientId);
    }

    public record RegisterClientRequest(
            String documentType,
            String documentNumber,
            @NotBlank String firstName,
            @NotBlank String lastName,
            LocalDate birthDate,
            String gender,
            @Email String email,
            String phone,
            String address,
            String city,
            UUID mainBranchId,
            String emergencyContactName,
            String emergencyContactPhone,
            String notes,
            /* What the gym asks that Virtue does not ship. */
            java.util.Map<String, String> customFields) {
    }

    public record UpdateClientRequest(
            String documentType,
            String documentNumber,
            String firstName,
            String lastName,
            LocalDate birthDate,
            String gender,
            @Email String email,
            String phone,
            String address,
            String city,
            String emergencyContactName,
            String emergencyContactPhone,
            String notes,
            java.util.Map<String, String> customFields) {
    }

    public record MainBranchRequest(@NotNull UUID branchId) {
    }
}
