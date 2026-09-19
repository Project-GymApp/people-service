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
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The gym's employees: the people who actually use Virtue.
 *
 * <p>Only employees authenticate (001 FR-220), so this is the record the whole
 * platform's access model rests on. Deactivating one is therefore not a tidying
 * operation — it is how someone loses access, by way of the event Auth consumes
 * to destroy their credential and revoke their sessions (spec FR-025).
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
     * here is one person with two roles (spec FR-006).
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
        // permissions are roles, and roles are Auth's (Constitution IX).
        events.staffUpdated(profile.getId(), changed);
    }

    /**
     * The employee leaves. Their record stays; their access does not — Auth
     * consumes the published fact and destroys the credential (spec FR-025).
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

    @Transactional(readOnly = true)
    public List<EmployeeDetail> list(ActivationStatus status, UUID branchId, UUID positionId) {
        UUID tenantId = TenantContext.require();
        return staff.findAll().stream()
                .filter(profile -> tenantId.equals(profile.getTenantId()))
                .filter(profile -> status == null || profile.getStatus() == status)
                .filter(profile -> branchId == null || branchId.equals(profile.getMainBranchId()))
                .filter(profile -> positionId == null || positionId.equals(profile.getPositionId()))
                .map(profile -> find(profile.getId()))
                .toList();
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
