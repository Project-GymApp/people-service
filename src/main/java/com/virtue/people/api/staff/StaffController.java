package com.virtue.people.api.staff;

import com.virtue.people.api.paging.Page;
import com.virtue.people.api.paging.PageRequest;
import com.virtue.people.domain.person.ActivationStatus;
import com.virtue.people.domain.person.MainBranchService;
import com.virtue.people.domain.staff.StaffService;
import com.virtue.people.domain.staff.StaffService.EmployeeDetail;
import com.virtue.people.domain.staff.StaffService.Employment;
import com.virtue.people.domain.staff.StaffService.NewEmployee;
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
 * The gym's employees.
 *
 * <p>No endpoint here assigns, removes or reads a role or a permission — that is
 * the Auth Service's, and {@code NoAuthorizationSurfaceTest} fails the build if
 * one appears. Nor is there any way to remove an employee profile from a
 * person: deactivation is the only exit.
 */
@RestController
@RequestMapping("/api/v1/staff")
public class StaffController {

    private final StaffService staff;
    private final MainBranchService mainBranch;

    public StaffController(StaffService staff, MainBranchService mainBranch) {
        this.staff = staff;
        this.mainBranch = mainBranch;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('staff.create')")
    public Employment register(@Valid @RequestBody RegisterEmployeeRequest request) {
        // Validated before the transaction opens: no lock is held across the call.
        UUID branchId = mainBranch.validate(request.mainBranchId());

        return staff.register(new NewEmployee(request.documentType(), request.documentNumber(),
                request.firstName(), request.lastName(), request.birthDate(), request.gender(),
                request.email(), request.phone(), request.address(), request.city(),
                request.positionId(), request.hireDate()), branchId);
    }

    @GetMapping
    @PreAuthorize("hasAuthority('staff.read')")
    public Page<EmployeeDetail> search(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String document,
            @RequestParam(required = false) String email,
            @RequestParam(required = false) ActivationStatus status,
            @RequestParam(required = false) UUID branchId,
            @RequestParam(required = false) UUID positionId,
            @RequestParam(required = false) Integer limit,
            @RequestParam(required = false) String cursor) {
        PageRequest page = PageRequest.of(limit, cursor);
        StaffService.Found found = staff.search(
                new StaffService.Filters(q, document, email, status, branchId, positionId),
                page.after().orElse(null), page.limit());
        return found.nextAfter() == null
                ? Page.last(found.items())
                : Page.of(found.items(), PageRequest.encode(found.nextAfter()));
    }

    @GetMapping("/{staffId}")
    @PreAuthorize("hasAuthority('staff.read')")
    public EmployeeDetail find(@PathVariable UUID staffId) {
        return staff.find(staffId);
    }

    @PatchMapping("/{staffId}")
    @PreAuthorize("hasAuthority('staff.update')")
    public EmployeeDetail update(@PathVariable UUID staffId,
            @RequestBody UpdateEmployeeRequest request) {
        staff.update(staffId, request.positionId(), request.hireDate());
        return staff.find(staffId);
    }

    /** Publishes the fact Auth consumes to destroy the credential. */
    @PostMapping("/{staffId}/deactivate")
    @PreAuthorize("hasAuthority('staff.update')")
    public EmployeeDetail deactivate(@PathVariable UUID staffId) {
        staff.deactivate(staffId);
        return staff.find(staffId);
    }

    @PostMapping("/{staffId}/activate")
    @PreAuthorize("hasAuthority('staff.update')")
    public EmployeeDetail activate(@PathVariable UUID staffId) {
        staff.activate(staffId);
        return staff.find(staffId);
    }

    @PutMapping("/{staffId}/main-branch")
    @PreAuthorize("hasAuthority('staff.update')")
    public EmployeeDetail assignMainBranch(@PathVariable UUID staffId,
            @Valid @RequestBody MainBranchRequest request) {
        UUID branchId = mainBranch.validate(request.branchId());
        mainBranch.assignToStaff(staffId, branchId);
        return staff.find(staffId);
    }

    public record RegisterEmployeeRequest(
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
            @NotNull UUID positionId,
            LocalDate hireDate,
            UUID mainBranchId) {
    }

    public record UpdateEmployeeRequest(UUID positionId, LocalDate hireDate) {
    }

    public record MainBranchRequest(@NotNull UUID branchId) {
    }
}
