package com.virtue.people.domain.staff;

import com.virtue.people.api.error.ApiException;
import com.virtue.people.security.TenantContext;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The read side other services see: employee facts, narrowed to what a contract
 * is allowed to carry.
 *
 * <p>It exists so no controller reaches into storage itself. A controller that
 * queries repositories ends up holding the rule about what a caller may see,
 * which is the rule leaving the service that owns it (Constitution VI).
 */
@Service
public class StaffDirectory {

    private final StaffRepository staff;

    public StaffDirectory(StaffRepository staff) {
        this.staff = staff;
    }

    /**
     * Contract C4. An employee of another gym is reported exactly as one that
     * does not exist: a 403 would itself confirm the identifier is real.
     */
    @Transactional(readOnly = true)
    public ActiveEmployee confirmActive(UUID staffId) {
        Staff profile = staff.findByIdAndTenantId(staffId, TenantContext.require())
                .orElseThrow(() -> ApiException.notFound("That employee"));
        return new ActiveEmployee(profile.getId(), profile.getUserId(), profile.isActive());
    }

    public record ActiveEmployee(UUID staffId, UUID userId, boolean active) {
    }
}
