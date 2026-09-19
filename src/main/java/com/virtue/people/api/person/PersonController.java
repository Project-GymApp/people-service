package com.virtue.people.api.person;

import com.virtue.people.domain.person.PersonStatusService;
import com.virtue.people.domain.person.PersonView;
import com.virtue.people.domain.person.PersonViewService;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The person behind the profiles.
 *
 * <p>Clients and employees are roles someone plays; this is the record of who
 * they are, and the only place the two meet. Deactivating here is the whole
 * person leaving the gym — it takes both profiles with it (clarification C2) —
 * whereas deactivating a profile ends one role and leaves the other alone.
 */
@RestController
@RequestMapping("/api/v1/people")
public class PersonController {

    private final PersonViewService view;
    private final PersonStatusService status;

    public PersonController(PersonViewService view, PersonStatusService status) {
        this.view = view;
        this.status = status;
    }

    @GetMapping("/{userId}")
    @PreAuthorize("hasAuthority('users.read')")
    public PersonView find(@PathVariable UUID userId) {
        return view.find(userId);
    }

    /**
     * The person leaves the gym entirely: both profiles follow, and the employee
     * one taking their access with it (spec FR-009, FR-009c).
     */
    @PostMapping("/{userId}/deactivate")
    @PreAuthorize("hasAuthority('users.update')")
    public PersonView deactivate(@PathVariable UUID userId) {
        status.deactivate(userId);
        return view.find(userId);
    }

    /**
     * The person only. Neither profile comes back on its own, so nobody silently
     * regains employment — and with it access — by being reinstated as a member
     * (spec FR-009b).
     */
    @PostMapping("/{userId}/activate")
    @PreAuthorize("hasAuthority('users.update')")
    public PersonView activate(@PathVariable UUID userId) {
        status.activate(userId);
        return view.find(userId);
    }
}
