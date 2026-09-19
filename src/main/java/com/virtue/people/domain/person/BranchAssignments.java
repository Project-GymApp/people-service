package com.virtue.people.domain.person;

import com.virtue.people.api.error.ApiException;
import com.virtue.people.api.error.ErrorTypes;
import com.virtue.people.domain.client.Client;
import com.virtue.people.domain.client.ClientRepository;
import com.virtue.people.domain.staff.Staff;
import com.virtue.people.domain.staff.StaffRepository;
import com.virtue.people.security.TenantContext;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Clarification C1's cleanup path: who is still assigned to the branch we just
 * closed, and how a gym moves them somewhere else without editing hundreds of
 * records one at a time.
 *
 * <p>002 guarantees that closing a branch never touches the assignments naming
 * it, and this service never re-validates one. That is deliberate — nothing
 * should rewrite a person's record as a side effect — but it leaves the gym with
 * work to do, and this is the tool for it.
 */
@Service
public class BranchAssignments {

    /**
     * The same cap as contract C3, so the platform has one number rather than
     * two. At a few thousand people per gym the move is a short transaction well
     * inside it.
     */
    public static final int MAX_MOVED = 500;

    private final ClientRepository clients;
    private final StaffRepository staff;
    private final PersonRepository people;
    private final PersonEvents events;

    public BranchAssignments(ClientRepository clients, StaffRepository staff,
            PersonRepository people, PersonEvents events) {
        this.clients = clients;
        this.staff = staff;
        this.people = people;
        this.events = events;
    }

    /**
     * Who is assigned to a branch — including an inactive one, which is the
     * whole point of the screen this serves (spec FR-037).
     */
    @Transactional(readOnly = true)
    public List<Assignment> assignedTo(UUID branchId, ProfileType profileType,
            ActivationStatus status) {
        UUID tenantId = TenantContext.require();
        List<Assignment> assignments = new ArrayList<>();

        if (profileType != ProfileType.STAFF) {
            clients.findByTenantIdAndMainBranchId(tenantId, branchId).stream()
                    .filter(client -> status == null || client.getStatus() == status)
                    .map(client -> new Assignment(ProfileType.CLIENT, client.getId(),
                            client.getUserId(), client.getStatus(), client.getMainBranchId(), null))
                    .forEach(assignments::add);
        }
        if (profileType != ProfileType.CLIENT) {
            staff.findByTenantIdAndMainBranchId(tenantId, branchId).stream()
                    .filter(profile -> status == null || profile.getStatus() == status)
                    .map(profile -> new Assignment(ProfileType.STAFF, profile.getId(),
                            profile.getUserId(), profile.getStatus(), profile.getMainBranchId(),
                            null))
                    .forEach(assignments::add);
        }

        Map<UUID, Person> byId = people.findAllById(
                        assignments.stream().map(Assignment::userId).distinct().toList()).stream()
                .collect(Collectors.toMap(Person::getId, Function.identity()));

        return assignments.stream()
                .map(assignment -> assignment.withName(byId.get(assignment.userId())))
                .toList();
    }

    /**
     * Moves a selection to a branch already confirmed active by the caller.
     *
     * <p>Atomic: every selected person moves or none does. That is what makes the
     * operation safe to retry after a timeout — a partial application would leave
     * the gym unable to tell what still needed doing.
     *
     * <p>Anyone already on the target is left alone and produces no event; an
     * inactive profile moves as readily as an active one, because otherwise
     * inactive people would be stranded on a closed branch for good
     * (spec FR-039d, FR-039f).
     */
    @Transactional
    public MoveResult move(UUID targetBranchId, List<UUID> clientIds, List<UUID> staffIds) {
        UUID tenantId = TenantContext.require();
        int asked = size(clientIds) + size(staffIds);
        if (asked == 0) {
            throw ApiException.ruleViolated("Select at least one person to move.");
        }
        if (asked > MAX_MOVED) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, ErrorTypes.VALIDATION_FAILED,
                    "Too many people",
                    "At most " + MAX_MOVED + " people may be moved in one operation.");
        }

        List<Client> selectedClients = size(clientIds) == 0
                ? List.of()
                : clients.findByTenantIdAndIdIn(tenantId, clientIds);
        List<Staff> selectedStaff = size(staffIds) == 0
                ? List.of()
                : staff.findByTenantIdAndIdIn(tenantId, staffIds);

        // Naming someone this gym cannot see stops the whole operation. Moving
        // the rest regardless would leave the caller to work out which of their
        // selection took effect.
        requireAllFound(clientIds, selectedClients.stream().map(Client::getId).toList(), "client");
        requireAllFound(staffIds, selectedStaff.stream().map(Staff::getId).toList(), "employee");

        int moved = 0;
        int skipped = 0;

        for (Client client : selectedClients) {
            if (Objects.equals(client.getMainBranchId(), targetBranchId)) {
                skipped++;
                continue;
            }
            UUID from = client.getMainBranchId();
            client.assignMainBranch(targetBranchId);
            events.clientBranchChanged(client.getId(), from, targetBranchId);
            moved++;
        }
        for (Staff profile : selectedStaff) {
            if (Objects.equals(profile.getMainBranchId(), targetBranchId)) {
                skipped++;
                continue;
            }
            UUID from = profile.getMainBranchId();
            profile.assignMainBranch(targetBranchId);
            events.staffBranchChanged(profile.getId(), from, targetBranchId);
            moved++;
        }

        return new MoveResult(moved, skipped);
    }

    private void requireAllFound(List<UUID> asked, List<UUID> found, String what) {
        if (asked == null) {
            return;
        }
        List<UUID> missing = asked.stream().filter(id -> !found.contains(id)).toList();
        if (!missing.isEmpty()) {
            // Not found, never forbidden: a record belonging to another gym must
            // be indistinguishable from one that does not exist (spec FR-065).
            throw ApiException.notFound("The " + what + " " + missing.getFirst());
        }
    }

    private int size(List<UUID> ids) {
        return ids == null ? 0 : ids.size();
    }

    public enum ProfileType {
        CLIENT,
        STAFF
    }

    public record Assignment(ProfileType profileType, UUID profileId, UUID userId,
            ActivationStatus status, UUID mainBranchId, String displayName) {

        Assignment withName(Person person) {
            return new Assignment(profileType, profileId, userId, status, mainBranchId,
                    person == null ? null : person.displayName());
        }
    }

    public record MoveResult(int moved, int skipped) {
    }
}
