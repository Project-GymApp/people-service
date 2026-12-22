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

    @PostMapping("/{userId}/deactivate")
    @PreAuthorize("hasAuthority('users.update')")
    public PersonView deactivate(@PathVariable UUID userId) {
        status.deactivate(userId);
        return view.find(userId);
    }

    @PostMapping("/{userId}/activate")
    @PreAuthorize("hasAuthority('users.update')")
    public PersonView activate(@PathVariable UUID userId) {
        status.activate(userId);
        return view.find(userId);
    }
}
