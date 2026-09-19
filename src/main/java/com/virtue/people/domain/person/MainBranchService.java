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

/**
 * Where a person belongs.
 *
 * <h2>Validated once, then left alone</h2>
 * A branch must exist, belong to this gym and be <em>active</em> at the moment it
 * is assigned (spec FR-031, FR-033). It is never re-validated afterwards: when a
 * gym closes a branch, the assignments that named it stay exactly as they are
 * (FR-033a, clarification C1), and the gym moves those people deliberately
 * rather than having the record rewritten under them.
 *
 * <h2>Why validation happens outside the transaction</h2>
 * The check is a network call. Making it inside the transaction that records the
 * assignment would hold a database lock open across the wire (spec FR-105), so
 * the branch is confirmed first and the write happens after.
 */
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

    /**
     * Confirms a branch may be assigned. Called before opening a transaction,
     * and by the bulk move once for a whole selection rather than once per
     * person.
     *
     * @throws ApiException 503 when Organization cannot be reached — the
     *     assignment is refused rather than recorded unvalidated (spec FR-032)
     */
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
