package com.virtue.people.api.operator;

import com.virtue.people.domain.person.OwnerProvisioningService;
import com.virtue.people.domain.person.OwnerProvisioningService.OwnerDetails;
import com.virtue.people.domain.person.OwnerProvisioningService.ProvisionedOwner;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The operator surface: served on its own port, authenticated by a static
 * credential, and refusing any staff session token whatever permissions it
 * carries (spec FR-051, FR-052).
 *
 * <p>A separate port rather than a path prefix, so one misconfigured route
 * cannot put the creation of a gym's first employee on the internet.
 */
@RestController
@RequestMapping("/operator/v1/tenants")
public class OwnerProvisioningController {

    private final OwnerProvisioningService provisioning;

    public OwnerProvisioningController(OwnerProvisioningService provisioning) {
        this.provisioning = provisioning;
    }

    /**
     * Creates the gym's owner. A retry returns the original result with 200
     * rather than creating a second person (spec FR-053).
     */
    @PostMapping("/{tenantId}/owner")
    public ResponseEntity<OwnerResponse> provisionOwner(@PathVariable UUID tenantId,
            @Valid @RequestBody ProvisionOwnerRequest request) {
        ProvisionedOwner owner = provisioning.provisionOwner(tenantId, new OwnerDetails(
                request.documentType(), request.documentNumber(),
                request.firstName(), request.lastName(), request.birthDate(), request.gender(),
                request.email(), request.phone(), request.positionName()));

        OwnerResponse body = new OwnerResponse(owner.userId(), owner.staffId(), owner.positionId());
        return ResponseEntity.status(owner.created() ? HttpStatus.CREATED : HttpStatus.OK)
                .body(body);
    }

    public record ProvisionOwnerRequest(
            String documentType,
            String documentNumber,
            @NotBlank String firstName,
            @NotBlank String lastName,
            LocalDate birthDate,
            String gender,
            /* The owner signs in, so they need the identifier sign-in resolves. */
            @NotBlank @Email String email,
            String phone,
            @NotBlank String positionName) {
    }

    public record OwnerResponse(UUID userId, UUID staffId, UUID positionId) {
    }
}
