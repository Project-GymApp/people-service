package com.virtue.people.api.branchmove;

import com.virtue.people.domain.person.ActivationStatus;
import com.virtue.people.domain.person.BranchAssignments;
import com.virtue.people.domain.person.BranchAssignments.Assignment;
import com.virtue.people.domain.person.BranchAssignments.MoveResult;
import com.virtue.people.domain.person.BranchAssignments.ProfileType;
import com.virtue.people.domain.person.MainBranchService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Clarification C1's menu: see who is still on a closed branch, select them, and
 * move them somewhere the gym still operates.
 *
 * <p>Nothing here happens automatically. Closing a branch leaves every
 * assignment exactly as it was, and a gym decides deliberately where those
 * people go — which is the difference between a record the gym maintains and one
 * the system rewrites behind it.
 */
@RestController
@RequestMapping("/api/v1/people")
public class BranchAssignmentController {

    private final BranchAssignments assignments;
    private final MainBranchService mainBranch;

    public BranchAssignmentController(BranchAssignments assignments,
            MainBranchService mainBranch) {
        this.assignments = assignments;
        this.mainBranch = mainBranch;
    }

    /**
     * Accepts an <em>inactive</em> branch quite deliberately: "who is still
     * assigned to the one we closed" is the question this answers.
     */
    @GetMapping
    @PreAuthorize("hasAuthority('users.read')")
    public List<Assignment> assignedTo(
            @RequestParam UUID branchId,
            @RequestParam(required = false) ProfileType profileType,
            @RequestParam(required = false) ActivationStatus status) {
        return assignments.assignedTo(branchId, profileType, status);
    }

    /**
     * Moves many people at once.
     *
     * <p>The target branch is confirmed <strong>once</strong> for the whole
     * operation, before the transaction opens: the answer cannot differ between
     * rows of one request, and 500 calls to Organization for one operation would
     * be exactly the chatty coupling a service boundary is meant to prevent.
     *
     * <p>Requires the same permission as assigning a branch to one person —
     * moving many is not a distinct authority (spec FR-039g). A selection
     * spanning both kinds needs both.
     */
    @PostMapping("/main-branch/move")
    @PreAuthorize("(#request.clientIds() == null or #request.clientIds().isEmpty() "
            + "or hasAuthority('clients.update')) "
            + "and (#request.staffIds() == null or #request.staffIds().isEmpty() "
            + "or hasAuthority('staff.update'))")
    public MoveResult move(@Valid @RequestBody MoveRequest request) {
        UUID target = mainBranch.validate(request.targetBranchId());
        return assignments.move(target, request.clientIds(), request.staffIds());
    }

    public record MoveRequest(@NotNull UUID targetBranchId, List<UUID> clientIds,
            List<UUID> staffIds) {
    }
}
