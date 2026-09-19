package com.virtue.people.api.internal;

import com.virtue.people.api.error.ApiException;
import com.virtue.people.domain.staff.Staff;
import com.virtue.people.domain.staff.StaffRepository;
import com.virtue.people.security.TenantContext;
import java.util.UUID;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Contract C4 — confirm an employee exists and is active.
 *
 * <p>Called by Auth before it creates a credential or grants a role, and by
 * Organization before it records a tenant owner or a branch manager. Both arrive
 * with no session: Organization's call happens during provisioning, where no
 * staff session for that tenant can exist at all, which is why the tenant
 * travels in {@code X-Virtue-Tenant-Id} (research R-006).
 *
 * <p>An employee from another tenant is answered exactly as one that does not
 * exist. A 403 would itself disclose that the identifier is real.
 */
@RestController
@RequestMapping("/internal/v1/staff")
public class StaffInternalController {

    private final StaffRepository staff;

    public StaffInternalController(StaffRepository staff) {
        this.staff = staff;
    }

    @GetMapping("/{staffId}/active")
    @Transactional(readOnly = true)
    public StaffActiveResponse confirmActive(@PathVariable UUID staffId) {
        Staff profile = staff.findByIdAndTenantId(staffId, TenantContext.require())
                .orElseThrow(() -> ApiException.notFound("That employee"));
        return new StaffActiveResponse(profile.getId(), profile.getUserId(), profile.isActive());
    }

    /** Field-for-field what organization-service already deserialises. */
    public record StaffActiveResponse(UUID staffId, UUID userId, boolean active) {
    }
}
