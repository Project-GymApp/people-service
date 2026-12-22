package com.virtue.people.api.internal;

import com.virtue.people.domain.staff.StaffDirectory;
import com.virtue.people.domain.staff.StaffDirectory.ActiveEmployee;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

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

    public record StaffActiveResponse(UUID staffId, UUID userId, boolean active) {
    }
}
