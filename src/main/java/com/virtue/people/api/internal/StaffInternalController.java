package com.virtue.people.api.internal;

import com.virtue.people.domain.staff.StaffDirectory;
import com.virtue.people.domain.staff.StaffDirectory.ActiveEmployee;
import java.util.UUID;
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
 * travels in {@code X-Virtue-Tenant-Id} and {@code InternalTenantFilter} refuses
 * a request without it (research R-006).
 */
@RestController
@RequestMapping("/internal/v1/staff")
public class StaffInternalController {

    private final StaffDirectory directory;

    public StaffInternalController(StaffDirectory directory) {
        this.directory = directory;
    }

    @GetMapping("/{staffId}/active")
    public StaffActiveResponse confirmActive(@PathVariable UUID staffId) {
        ActiveEmployee employee = directory.confirmActive(staffId);
        return new StaffActiveResponse(employee.staffId(), employee.userId(), employee.active());
    }

    /** Field-for-field what organization-service already deserialises. */
    public record StaffActiveResponse(UUID staffId, UUID userId, boolean active) {
    }
}
