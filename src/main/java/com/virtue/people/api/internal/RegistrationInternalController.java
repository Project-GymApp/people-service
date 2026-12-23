package com.virtue.people.api.internal;

import com.virtue.people.domain.registration.RegistrationConfirmation;
import com.virtue.people.domain.registration.RegistrationConfirmation.Confirmed;
import com.virtue.people.domain.registration.RegistrationConfirmation.Opened;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/internal/v1/registrations")
public class RegistrationInternalController {

    private final RegistrationConfirmation registrations;

    public RegistrationInternalController(RegistrationConfirmation registrations) {
        this.registrations = registrations;
    }

    public record Link(@NotBlank String link) {
    }

    @PostMapping("/resolve")
    public Opened resolve(@Valid @RequestBody Link request) {
        return registrations.resolve(request.link());
    }

    @PostMapping("/confirm")
    public Confirmed confirm(@Valid @RequestBody Link request) {
        return registrations.confirm(request.link());
    }
}
