package com.virtue.people.domain.position;

import com.virtue.people.domain.person.ActivationStatus;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface PositionRepository extends JpaRepository<Position, UUID> {

    Optional<Position> findByIdAndTenantId(UUID id, UUID tenantId);

    List<Position> findByTenantIdOrderByNameAsc(UUID tenantId);

    List<Position> findByTenantIdAndStatusOrderByNameAsc(UUID tenantId, ActivationStatus status);

    /** Case-insensitive, matching the unique index that enforces it. */
    @Query("select p from Position p where p.tenantId = :tenantId and lower(p.name) = lower(:name)")
    Optional<Position> findByTenantAndName(UUID tenantId, String name);
}
