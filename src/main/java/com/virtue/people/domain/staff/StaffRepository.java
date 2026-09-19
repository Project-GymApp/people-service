package com.virtue.people.domain.staff;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface StaffRepository extends JpaRepository<Staff, UUID> {

    Optional<Staff> findByIdAndTenantId(UUID id, UUID tenantId);

    Optional<Staff> findByUserIdAndTenantId(UUID userId, UUID tenantId);

    boolean existsByUserIdAndTenantId(UUID userId, UUID tenantId);

    List<Staff> findByTenantIdAndMainBranchId(UUID tenantId, UUID mainBranchId);

    List<Staff> findByTenantIdAndIdIn(UUID tenantId, List<UUID> ids);

    boolean existsByTenantIdAndPositionId(UUID tenantId, UUID positionId);
}
