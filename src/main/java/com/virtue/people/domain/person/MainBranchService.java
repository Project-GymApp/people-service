package com.virtue.people.domain.person;

import com.virtue.people.api.error.ApiException;
import com.virtue.people.client.organization.OrganizationClient;
import com.virtue.people.client.organization.OrganizationClient.Branch;
import com.virtue.people.domain.client.Client;
import com.virtue.people.domain.client.ClientRepository;
import com.virtue.people.domain.staff.Staff;
import com.virtue.people.domain.staff.StaffRepository;
import com.virtue.people.security.TenantContext;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MainBranchService {

    private final OrganizationClient organization;
    private final ClientRepository clients;
    private final StaffRepository staff;
    private final PersonEvents events;

    public MainBranchService(OrganizationClient organization, ClientRepository clients,
            StaffRepository staff, PersonEvents events) {
        this.organization = organization;
        this.clients = clients;
        this.staff = staff;
        this.events = events;
    }

    public UUID validate(UUID branchId) {
        if (branchId == null) {
            return null;
        }
        Branch branch = organization.findBranch(branchId)
                .orElseThrow(() -> ApiException.notFound("That branch"));
        if (!branch.isActive()) {
            throw ApiException.ruleViolated(
                    "That branch is inactive. Choose a branch the gym is still operating.");
        }
        return branch.branchId();
    }

    @Transactional
    public void assignToClient(UUID clientId, UUID validatedBranchId) {
        Client client = clients.findByIdAndTenantId(clientId, TenantContext.require())
                .orElseThrow(() -> ApiException.notFound("That client"));

        UUID previous = client.getMainBranchId();
        if (java.util.Objects.equals(previous, validatedBranchId)) {
            return;
        }
        client.assignMainBranch(validatedBranchId);
        events.clientBranchChanged(client.getId(), previous, validatedBranchId);
    }

    @Transactional
    public void assignToStaff(UUID staffId, UUID validatedBranchId) {
        Staff profile = staff.findByIdAndTenantId(staffId, TenantContext.require())
                .orElseThrow(() -> ApiException.notFound("That employee"));

        UUID previous = profile.getMainBranchId();
        if (java.util.Objects.equals(previous, validatedBranchId)) {
            return;
        }
        profile.assignMainBranch(validatedBranchId);
        events.staffBranchChanged(profile.getId(), previous, validatedBranchId);
    }
}
