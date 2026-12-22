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

    @GetMapping
    @PreAuthorize("hasAuthority('users.read')")
    public List<Assignment> assignedTo(
            @RequestParam UUID branchId,
            @RequestParam(required = false) ProfileType profileType,
            @RequestParam(required = false) ActivationStatus status) {
        return assignments.assignedTo(branchId, profileType, status);
    }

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
