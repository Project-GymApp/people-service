package com.virtue.people.domain.registration;

import com.virtue.people.api.error.ApiException;
import com.virtue.people.api.error.ErrorTypes;
import com.virtue.people.domain.field.PersonField;
import com.virtue.people.domain.field.PersonFieldService;
import com.virtue.people.domain.person.PersonRepository;
import com.virtue.people.events.DeliveryWriter;
import com.virtue.people.persistence.TenantScope;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RegistrationService {

    private static final int ADULT_AT = 18;
    private static final UUID NOBODY = new UUID(0, 0);

    private final RegistrationRepository registrations;
    private final RegistrationMessages messages;
    private final PersonRepository people;
    private final PersonFieldService fields;
    private final DeliveryWriter deliveries;
    private final TenantScope tenantScope;
    private final JdbcClient jdbc;
    private final String privacyVersion;

    RegistrationService(RegistrationRepository registrations, RegistrationMessages messages,
            PersonRepository people, PersonFieldService fields, DeliveryWriter deliveries,
            TenantScope tenantScope, JdbcClient jdbc,
            @Value("${virtue.registration.privacy-version}") String privacyVersion) {
        this.registrations = registrations;
        this.messages = messages;
        this.people = people;
        this.fields = fields;
        this.deliveries = deliveries;
        this.tenantScope = tenantScope;
        this.jdbc = jdbc;
        this.privacyVersion = privacyVersion;
    }

    public record AskedField(String name, String label, String type, List<String> options) {
    }

    public record Form(List<AskedField> fields, String privacyVersion) {
    }

    public record Sent(String correction, Instant expiresAt) {
    }

    @Transactional(readOnly = true)
    public Form form(ShownGym gym) {
        tenantScope.adopt(gym.tenantId());
        return new Form(fields.askedWhenRegistering().stream().map(this::asked).toList(), privacyVersion);
    }

    private AskedField asked(PersonField field) {
        List<String> options = fields.choicesOf(field);
        return new AskedField(field.getName(), field.getLabel(), field.getType().name(),
                options.isEmpty() ? null : options);
    }

    @Transactional
    public Sent send(ShownGym gym, NewRegistration sent, String source) {
        tenantScope.adopt(gym.tenantId());
        LocalDate today = LocalDate.now(gym.timezone());
        Map<String, String> answers = fields.answersAsked(sent.fields());
        RegistrationDetails details = RegistrationDetails.of(sent, answers, fields.problemsRegistering(answers),
                gym.activeBranchIds(), today);
        if (!privacyVersion.equals(sent.privacyVersion())) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, ErrorTypes.PRIVACY_VERSION_STALE,
                    "The text changed", "The text about the use of the data changed. Read it again.");
        }
        if (details.birthDate().plusYears(ADULT_AT).isAfter(today)) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, ErrorTypes.UNDER_AGE, "Under age",
                    "Someone younger than 18 registers at the gym with the adult responsible.");
        }

        Instant now = now();
        lock(gym.tenantId(), details.email());
        messages.count(source, details.email(), gym.tenantId(), now);
        discardWaiting(gym.tenantId(), details.email(), NOBODY);
        OneUseCode link = OneUseCode.forLink();
        OneUseCode correction = OneUseCode.forCorrection(gym.tenantId());
        Registration registration = registrations.saveAndFlush(Registration.waiting(gym, details, privacyVersion,
                link.fingerprint(), correction.fingerprint(), now));
        jdbc.sql("INSERT INTO registration_schedule (registration_id, tenant_id, expires_at) VALUES (?, ?, ?)")
                .params(registration.getId(), gym.tenantId(), Timestamp.from(registration.getExpiresAt())).update();
        deliver(registration, link);
        return new Sent(correction.value(), registration.getExpiresAt());
    }

    @Transactional
    public Instant correct(String code, String newEmail, String source) {
        OneUseCode correction = new OneUseCode(code);
        UUID tenantId = correction.tenantId().orElseThrow(RegistrationService::closed);
        tenantScope.adopt(tenantId);
        String current = registrations.addressToCorrect(tenantId, correction.fingerprint())
                .orElseThrow(RegistrationService::closed);
        String email = newEmail == null || newEmail.isBlank() ? current : RegistrationDetails.correctedEmail(newEmail);

        Instant now = now();
        lock(tenantId, current, email);
        Registration registration = registrations.lockByCorrectionHash(tenantId, correction.fingerprint())
                .filter(r -> r.isWaiting(now))
                .orElseThrow(RegistrationService::closed);
        messages.count(source, email, tenantId, now);
        discardWaiting(tenantId, email, registration.getId());
        OneUseCode link = OneUseCode.forLink();
        registration.sendAgain(email, link.fingerprint());
        registrations.saveAndFlush(registration);
        deliver(registration, link);
        return registration.getExpiresAt();
    }

    private void deliver(Registration registration, OneUseCode link) {
        String type = people.standing(registration.getTenantId(), registration.getEmail())
                .map(known -> known.isInactive() ? "REGISTRATION_CONTACT_GYM"
                        : known.getClient() != null ? "REGISTRATION_ALREADY_CLIENT" : "REGISTRATION_CONFIRMATION")
                .orElse("REGISTRATION_CONFIRMATION");
        Map<String, String> variables = Map.of(
                "gymName", registration.getGymName(),
                "gymSlug", registration.getGymSlug(),
                "firstName", registration.getFirstName());
        deliveries.write(registration.getTenantId(), type, registration.getEmail(), variables,
                type.equals("REGISTRATION_CONTACT_GYM") ? null : link.value(), registration.getExpiresAt());
    }

    private void lock(UUID tenantId, String... addresses) {
        Stream.of(addresses).map(a -> a.toLowerCase(Locale.ROOT)).distinct().sorted().forEach(address ->
                jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended(?, 17))")
                        .param(tenantId + ":" + address).query((row, n) -> 0).list());
    }

    private void discardWaiting(UUID tenantId, String email, UUID except) {
        jdbc.sql("""
                        WITH gone AS (
                            DELETE FROM registrations
                            WHERE tenant_id = ? AND lower(email) = lower(?) AND state = 'PENDING' AND id <> ?
                            RETURNING id)
                        DELETE FROM registration_schedule WHERE registration_id IN (SELECT id FROM gone)
                        """)
                .params(tenantId, email, except).update();
    }

    static Instant now() {
        return Instant.now().truncatedTo(ChronoUnit.MICROS);
    }

    private static ApiException closed() {
        return new ApiException(HttpStatus.GONE, ErrorTypes.CORRECTION_CLOSED, "No longer waiting",
                "That registration is no longer waiting. Start again.");
    }
}
