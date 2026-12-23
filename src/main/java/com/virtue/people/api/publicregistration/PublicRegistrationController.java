package com.virtue.people.api.publicregistration;

import com.virtue.people.client.organization.GymPageClient;
import com.virtue.people.domain.registration.NewRegistration;
import com.virtue.people.domain.registration.RegistrationService;
import com.virtue.people.domain.registration.RegistrationService.Form;
import com.virtue.people.domain.registration.RegistrationService.Sent;
import com.virtue.people.security.SourceAddress;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Instant;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/public/v1")
public class PublicRegistrationController {

    private final GymPageClient pages;
    private final RegistrationService registrations;
    private final SourceAddress source;

    public PublicRegistrationController(GymPageClient pages, RegistrationService registrations,
            SourceAddress source) {
        this.pages = pages;
        this.registrations = registrations;
        this.source = source;
    }

    public record Correction(String correction, String email) {
    }

    public record SentAgain(Instant expiresAt) {
    }

    @GetMapping("/gyms/{slug}/registration")
    public Form form(@PathVariable String slug) {
        return registrations.form(pages.shown(slug));
    }

    @PostMapping("/gyms/{slug}/registrations")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public Sent send(@PathVariable String slug, @RequestBody NewRegistration registration,
            HttpServletRequest request) {
        return registrations.send(pages.shown(slug), registration, source.of(request));
    }

    @PostMapping("/registrations/correction")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public SentAgain correct(@RequestBody Correction correction, HttpServletRequest request) {
        return new SentAgain(registrations.correct(correction.correction(), correction.email(), source.of(request)));
    }
}
