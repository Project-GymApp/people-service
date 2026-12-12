package com.virtue.people.domain.staff;

import com.virtue.people.api.error.ApiException;
import com.virtue.people.api.error.ErrorTypes;
import com.virtue.people.domain.person.ActivationStatus;
import com.virtue.people.domain.person.Person;
import com.virtue.people.domain.person.PersonEvents;
import com.virtue.people.domain.person.PersonRepository;
import com.virtue.people.domain.person.PersonUniqueness;
import com.virtue.people.domain.position.Position;
import com.virtue.people.domain.position.PositionRepository;
import com.virtue.people.security.TenantContext;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The gym's employees: the people who actually use Virtue.
 *
 * <p>Only employees authenticate, so this is the record the whole
 * platform's access model rests on. Deactivating one is therefore not a tidying
 * operation — it is how someone loses access, by way of the event Auth consumes
 * to destroy their credential and revoke their sessions.
 *
 * <p>There is deliberately no operation here that assigns a role or a
 * permission. Authorization belongs to Auth, and a job title grants nothing.
 */
@Service
public class StaffService {

    private final PersonRepository people;
    private final StaffRepository staff;
    private final PositionRepository positions;
    private final PersonEvents events;

    public StaffService(PersonRepository people, StaffRepository staff,
            PositionRepository positions, PersonEvents events) {
        this.people = people;
        this.staff = staff;
        this.positions = positions;
        this.events = events;
    }

    /**
     * Registers a person as an employee, or gives an existing person the
     * employee profile they do not have yet — the trainer who already trains
     * here is one person with two roles.
     */
    @Transactional
    public Employment register(NewEmployee details, UUID validatedBranchId) {
        UUID tenantId = TenantContext.require();
        Position position = requireAssignablePosition(details.positionId());

        Person person = findExisting(tenantId, details)
                .orElseGet(() -> savePerson(Person.register(tenantId,
                        details.documentType(), details.documentNumber(),
                        details.firstName(), details.lastName(), details.birthDate(),
                        details.gender(), details.email(), details.phone(),
                        details.address(), details.city())));

        if (!person.isActive()) {
            throw ApiException.ruleViolated(
                    "That person is inactive. Reactivate the person before employing them.");
        }
        if (staff.existsByUserIdAndTenantId(person.getId(), tenantId)) {
            throw ApiException.conflict(ErrorTypes.PROFILE_ALREADY_EXISTS, "Already employed",
                    "That person is already an employee of this gym.");
        }

        Staff profile;
        try {
            profile = staff.saveAndFlush(Staff.hire(tenantId, person.getId(), position.getId(),
                    details.hireDate() == null ? LocalDate.now() : details.hireDate(),
                    validatedBranchId));
        } catch (DataIntegrityViolationException e) {
            throw PersonUniqueness.translate(e);
        }

        events.staffRegistered(profile.getId(), person.getId(), person.displayName());
        return new Employment(profile.getId(), person.getId());
    }

    @Transactional
    public void update(UUID staffId, UUID positionId, LocalDate hireDate) {
        Staff profile = require(staffId);
        List<String> changed = new ArrayList<>();

        if (positionId != null && !positionId.equals(profile.getPositionId())) {
            requireAssignablePosition(positionId);
            changed.add("position");
        }
        if (hireDate != null && !hireDate.equals(profile.getHireDate())) {
            changed.add("hireDate");
        }
        if (changed.isEmpty()) {
            return;
        }

        profile.update(positionId, hireDate);
        // A change of job title changes nothing about what they may do: the
        // permissions are roles, and roles are Auth's.
        events.staffUpdated(profile.getId(), changed);
    }

    /**
     * The employee leaves. Their record stays; their access does not — Auth
     * consumes the published fact and destroys the credential.
     * This succeeds whether or not Auth is reachable.
     */
    @Transactional
    public void deactivate(UUID staffId) {
        Staff profile = require(staffId);
        if (!profile.isActive()) {
            return;
        }
        profile.deactivate();
        events.staffDeactivated(profile.getId());
    }

    @Transactional
    public void activate(UUID staffId) {
        Staff profile = require(staffId);
        Person person = people.findByIdAndTenantId(profile.getUserId(), TenantContext.require())
                .orElseThrow(() -> ApiException.notFound("That person"));
        if (!person.isActive()) {
            throw ApiException.ruleViolated(
                    "That person is inactive. Reactivate the person before their profile.");
        }
        profile.activate();
        events.staffUpdated(profile.getId(), List.of("status"));
    }

    @Transactional(readOnly = true)
    public EmployeeDetail find(UUID staffId) {
        Staff profile = require(staffId);
        Person person = people.findByIdAndTenantId(profile.getUserId(), TenantContext.require())
                .orElseThrow(() -> ApiException.notFound("That person"));
        Position position = positions.findByIdAndTenantId(profile.getPositionId(),
                TenantContext.require()).orElse(null);
        return EmployeeDetail.of(profile, person, position);
    }

    /**
     * The gym's employees, filtered and paged. It used to read every employee of
     * every gym and filter in memory, one query per row besides: unbounded, and a
     * scan across tenants for a tenant's question.
     */
    @Transactional(readOnly = true)
    public Found search(Filters filters, UUID after, int limit) {
        UUID tenantId = TenantContext.require();
        // One row more than asked for sets the cursor without a count query.
        List<Staff> found = staff.search(tenantId, filters.status(), filters.branchId(),
                filters.positionId(), blankToNull(filters.document()), lower(filters.email()),
                prefix(filters.name()), after, Limit.of(limit + 1));
        boolean more = found.size() > limit;
        List<Staff> visible = more ? found.subList(0, limit) : found;

        Map<UUID, Person> byPerson = people.findAllById(visible.stream().map(Staff::getUserId).toList())
                .stream().collect(Collectors.toMap(Person::getId, Function.identity()));
        Map<UUID, Position> byPosition = positions.findAllById(
                        visible.stream().map(Staff::getPositionId).filter(Objects::nonNull).distinct().toList())
                .stream().collect(Collectors.toMap(Position::getId, Function.identity()));
        List<EmployeeDetail> items = visible.stream()
                .map(profile -> EmployeeDetail.of(profile, byPerson.get(profile.getUserId()),
                        byPosition.get(profile.getPositionId())))
                .toList();
        return new Found(items, more ? visible.getLast().getId() : null);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static String lower(String value) {
        String trimmed = blankToNull(value);
        return trimmed == null ? null : trimmed.toLowerCase(Locale.ROOT);
    }

    /** By prefix, as clients: "lu" finds Luis Mora. */
    private static String prefix(String name) {
        String normalised = lower(name);
        return normalised == null ? null : normalised + "%";
    }

    /** Every filter optional; null means "do not narrow by this". */
    public record Filters(String name, String document, String email, ActivationStatus status,
            UUID branchId, UUID positionId) {
    }

    /** {@code nextAfter} is null on the last page. */
    public record Found(List<EmployeeDetail> items, UUID nextAfter) {
    }

    private Staff require(UUID staffId) {
        return staff.findByIdAndTenantId(staffId, TenantContext.require())
                .orElseThrow(() -> ApiException.notFound("That employee"));
    }

    private Position requireAssignablePosition(UUID positionId) {
        Position position = positions.findByIdAndTenantId(positionId, TenantContext.require())
                .orElseThrow(() -> ApiException.notFound("That job title"));
        if (!position.isActive()) {
            throw ApiException.ruleViolated(
                    "That job title is inactive. Choose one the gym still uses.");
        }
        return position;
    }

    private Person savePerson(Person person) {
        try {
            return people.saveAndFlush(person);
        } catch (DataIntegrityViolationException e) {
            throw PersonUniqueness.translate(e);
        }
    }

    private Optional<Person> findExisting(UUID tenantId, NewEmployee details) {
        if (details.email() != null) {
            Optional<Person> byEmail = people.findByTenantAndEmail(tenantId, details.email());
            if (byEmail.isPresent()) {
                return byEmail;
            }
        }
        if (details.documentNumber() != null) {
            return people.findByTenantAndDocument(tenantId, details.documentType(),
                    details.documentNumber());
        }
        return Optional.empty();
    }

    public record NewEmployee(
            String documentType,
            String documentNumber,
            String firstName,
            String lastName,
            LocalDate birthDate,
            String gender,
            String email,
            String phone,
            String address,
            String city,
            UUID positionId,
            LocalDate hireDate) {
    }

    public record Employment(UUID staffId, UUID userId) {
    }

    public record EmployeeDetail(
            UUID staffId,
            UUID userId,
            String firstName,
            String lastName,
            String email,
            String phone,
            UUID positionId,
            String positionName,
            LocalDate hireDate,
            ActivationStatus personStatus,
            ActivationStatus status,
            UUID mainBranchId) {

        static EmployeeDetail of(Staff profile, Person person, Position position) {
            return new EmployeeDetail(profile.getId(), person.getId(),
                    person.getFirstName(), person.getLastName(), person.getEmail(),
                    person.getPhone(), profile.getPositionId(),
                    position == null ? null : position.getName(),
                    profile.getHireDate(), person.getStatus(), profile.getStatus(),
                    profile.getMainBranchId());
        }
    }
}
