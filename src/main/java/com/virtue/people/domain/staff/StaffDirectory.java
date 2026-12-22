package com.virtue.people.domain.staff;

import com.virtue.people.api.error.ApiException;
import com.virtue.people.security.TenantContext;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class StaffDirectory {

    private final StaffRepository staff;

    public StaffDirectory(StaffRepository staff) {
        this.staff = staff;
    }

    @Transactional(readOnly = true)
    public ActiveEmployee confirmActive(UUID staffId) {
        Staff profile = staff.findByIdAndTenantId(staffId, TenantContext.require())
                .orElseThrow(() -> ApiException.notFound("That employee"));
        return new ActiveEmployee(profile.getId(), profile.getUserId(), profile.isActive());
    }

    public record ActiveEmployee(UUID staffId, UUID userId, boolean active) {
    }
}
