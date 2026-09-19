package com.virtue.people.domain.position;

import com.virtue.people.api.error.ApiException;
import com.virtue.people.api.error.ErrorTypes;
import com.virtue.people.domain.person.ActivationStatus;
import com.virtue.people.security.TenantContext;
import java.util.List;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The gym's job titles.
 *
 * <p>A job title names what someone does and grants nothing (spec FR-021). The
 * permissions that decide what an employee may do in Virtue are roles, they live
 * in the Auth Service, and changing a title here changes none of them — which is
 * why a gym can rename "Recepcionista" to "Atención al cliente" without anyone
 * losing access.
 */
@Service
public class PositionService {

    private final PositionRepository positions;

    public PositionService(PositionRepository positions) {
        this.positions = positions;
    }

    @Transactional
    public Position create(String name, String description, String department) {
        try {
            return positions.saveAndFlush(
                    Position.create(TenantContext.require(), name, description, department));
        } catch (DataIntegrityViolationException e) {
            throw nameTaken();
        }
    }

    @Transactional
    public Position update(UUID positionId, String name, String description, String department) {
        Position position = require(positionId);
        position.update(name, description, department);
        try {
            positions.flush();
        } catch (DataIntegrityViolationException e) {
            throw nameTaken();
        }
        return position;
    }

    /**
     * Employees already holding it keep it: a closed job title is a decision
     * about future hiring, not a reason to rewrite anyone's record (FR-023).
     */
    @Transactional
    public Position deactivate(UUID positionId) {
        Position position = require(positionId);
        position.deactivate();
        return position;
    }

    @Transactional
    public Position activate(UUID positionId) {
        Position position = require(positionId);
        position.activate();
        return position;
    }

    @Transactional(readOnly = true)
    public List<Position> list(ActivationStatus status) {
        UUID tenantId = TenantContext.require();
        return status == null
                ? positions.findByTenantIdOrderByNameAsc(tenantId)
                : positions.findByTenantIdAndStatusOrderByNameAsc(tenantId, status);
    }

    @Transactional(readOnly = true)
    public Position find(UUID positionId) {
        return require(positionId);
    }

    /**
     * The title an employee may be given. Inactive titles are refused here
     * rather than at the database, so the message says why.
     */
    @Transactional(readOnly = true)
    public Position requireAssignable(UUID positionId) {
        Position position = require(positionId);
        if (!position.isActive()) {
            throw ApiException.ruleViolated(
                    "That job title is inactive. Choose one the gym still uses.");
        }
        return position;
    }

    private Position require(UUID positionId) {
        return positions.findByIdAndTenantId(positionId, TenantContext.require())
                .orElseThrow(() -> ApiException.notFound("That job title"));
    }

    private ApiException nameTaken() {
        return ApiException.conflict(ErrorTypes.POSITION_NAME_TAKEN, "Job title already exists",
                "This gym already has a job title with that name.");
    }
}
