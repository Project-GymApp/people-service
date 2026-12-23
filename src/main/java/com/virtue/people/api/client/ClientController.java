package com.virtue.people.api.client;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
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
import com.virtue.people.domain.client.DocumentMatch;
import com.virtue.people.domain.client.OnlineRegistrants;
import com.virtue.people.domain.client.OnlineRegistrants.Awaiting;
import com.virtue.people.domain.person.ActivationStatus;
import com.virtue.people.domain.person.MainBranchService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/clients")
public class ClientController {

    private final ClientService clients;
    private final ClientSearchService search;
    private final MainBranchService mainBranch;
    private final OnlineRegistrants registrants;

    public ClientController(ClientService clients, ClientSearchService search,
            MainBranchService mainBranch, OnlineRegistrants registrants) {
        this.clients = clients;
        this.search = search;
        this.mainBranch = mainBranch;
        this.registrants = registrants;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('clients.create')")
    public Registration register(@Valid @RequestBody RegisterClientRequest request) {
        UUID branchId = mainBranch.validate(request.mainBranchId());

        Registration registration = clients.register(new NewClient(request.documentType(), request.documentNumber(),
                request.firstName(), request.lastName(), request.birthDate(), request.gender(),
                request.email(), request.phone(), request.address(), request.city(),
                request.emergencyContactName(), request.emergencyContactPhone(), request.notes()),
                branchId, request.customFields());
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

    @GetMapping("/awaiting-enrollment")
    @PreAuthorize("hasAuthority('clients.read')")
    public AwaitingEnrollment awaitingEnrollment(@RequestParam(required = false) Integer limit,
            @RequestParam(required = false) String cursor) {
        PageRequest page = PageRequest.of(limit, cursor);
        OnlineRegistrants.AwaitingPage found = registrants.awaitingEnrollment(page.after().orElse(null), page.limit());
        return new AwaitingEnrollment(found.total(), found.items(),
                found.nextAfter() == null ? null : PageRequest.encode(found.nextAfter()));
    }

    @PostMapping("/{clientId}/document-check")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('clients.update')")
    public void checkDocument(@PathVariable UUID clientId,
            @RequestHeader(value = "If-Match", required = false) String ifMatch) {
        registrants.checkDocument(clientId, ifMatch);
    }

    @GetMapping("/{clientId}")
    @PreAuthorize("hasAuthority('clients.read')")
    public ResponseEntity<ClientRecord> find(@PathVariable UUID clientId) {
        return versioned(clientId);
    }

    @PatchMapping("/{clientId}")
    @PreAuthorize("hasAuthority('clients.update')")
    public ResponseEntity<ClientRecord> update(@PathVariable UUID clientId,
            @RequestHeader(value = "If-Match", required = false) String ifMatch,
            @RequestBody UpdateClientRequest request) {
        clients.update(clientId, new ClientChanges(request.documentType(), request.documentNumber(),
                request.firstName(), request.lastName(), request.birthDate(), request.gender(),
                request.email(), request.phone(), request.address(), request.city(),
                request.emergencyContactName(), request.emergencyContactPhone(), request.notes()),
                request.customFields(), ifMatch);
        return versioned(clientId);
    }

    @PostMapping("/{clientId}/deactivate")
    @PreAuthorize("hasAuthority('clients.update')")
    public ResponseEntity<ClientRecord> deactivate(@PathVariable UUID clientId,
            @RequestHeader(value = "If-Match", required = false) String ifMatch) {
        clients.deactivate(clientId, ifMatch);
        return versioned(clientId);
    }

    @PostMapping("/{clientId}/activate")
    @PreAuthorize("hasAuthority('clients.update')")
    public ResponseEntity<ClientRecord> activate(@PathVariable UUID clientId,
            @RequestHeader(value = "If-Match", required = false) String ifMatch) {
        clients.activate(clientId, ifMatch);
        return versioned(clientId);
    }

    @PutMapping("/{clientId}/main-branch")
    @PreAuthorize("hasAuthority('clients.update')")
    public ResponseEntity<ClientRecord> assignMainBranch(@PathVariable UUID clientId,
            @RequestHeader(value = "If-Match", required = false) String ifMatch,
            @Valid @RequestBody MainBranchRequest request) {
        UUID branchId = mainBranch.validate(request.branchId());
        clients.assignMainBranch(clientId, branchId, ifMatch);
        return versioned(clientId);
    }

    private ResponseEntity<ClientRecord> versioned(UUID clientId) {
        ClientDetail detail = clients.find(clientId);
        boolean readsClients = SecurityContextHolder.getContext().getAuthentication().getAuthorities().stream()
                .anyMatch(authority -> "clients.read".equals(authority.getAuthority()));
        return ResponseEntity.ok().eTag(detail.etag())
                .body(new ClientRecord(detail, readsClients ? registrants.matchOf(clientId) : null));
    }

    public record ClientRecord(@JsonUnwrapped ClientDetail detail, DocumentMatch documentMatch) {
    }

    public record AwaitingEnrollment(long total, List<Awaiting> items, String nextCursor) {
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
