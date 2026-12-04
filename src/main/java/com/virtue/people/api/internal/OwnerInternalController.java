package com.virtue.people.api.internal;

import com.virtue.people.api.error.ApiException;
import com.virtue.people.domain.person.OwnerProvisioningService;
import com.virtue.people.domain.person.OwnerProvisioningService.OwnerDetails;
import com.virtue.people.domain.person.OwnerProvisioningService.ProvisionedOwner;
import com.virtue.people.security.TenantContext;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Contract C31 (010): the service-token form of the operator's owner step, so
 * Platform Subscription's self sign-up creates a gym's first employee without
 * holding an operator credential. Same service, same effects, same idempotency
 * (the person's email or document), and no credential: that is Auth's step.
 *
 * <p>The tenant travels in {@code X-Virtue-Tenant-Id} like every internal call
 * and must be the gym in the path; a mismatch is a miss, not a cross-tenant write.
 */
@RestController
@RequestMapping("/internal/v1/tenants")
public class OwnerInternalController {

    private final OwnerProvisioningService provisioning;

    public OwnerInternalController(OwnerProvisioningService provisioning) {
        this.provisioning = provisioning;
    }

    @PostMapping("/{tenantId}/owner")
    public ResponseEntity<OwnerResponse> createOwner(@PathVariable UUID tenantId,
            @Valid @RequestBody CreateOwner request) {
        if (!tenantId.equals(TenantContext.require())) {
            throw ApiException.notFound("The gym");
        }
        ProvisionedOwner owner = provisioning.provisionOwner(tenantId, new OwnerDetails(
                request.documentType(), request.documentNumber(), request.firstName(),
                request.lastName(), null, null, request.email(), request.phone(),
                request.positionName()));
        return ResponseEntity.status(owner.created() ? HttpStatus.CREATED : HttpStatus.OK)
                .body(new OwnerResponse(owner.userId(), owner.staffId(), owner.positionId()));
    }

    public record CreateOwner(
            String documentType,
            String documentNumber,
            @NotBlank String firstName,
            @NotBlank String lastName,
            @NotBlank @Email String email,
            String phone,
            @NotBlank String positionName) {
    }

    public record OwnerResponse(UUID userId, UUID staffId, UUID positionId) {
    }
}
