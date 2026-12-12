package com.virtue.people.domain.staff;

import com.virtue.people.domain.person.ActivationStatus;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface StaffRepository extends JpaRepository<Staff, UUID> {

    Optional<Staff> findByIdAndTenantId(UUID id, UUID tenantId);

    Optional<Staff> findByUserIdAndTenantId(UUID userId, UUID tenantId);

    boolean existsByUserIdAndTenantId(UUID userId, UUID tenantId);

    List<Staff> findByTenantIdAndMainBranchId(UUID tenantId, UUID mainBranchId);

    List<Staff> findByTenantIdAndIdIn(UUID tenantId, List<UUID> ids);

    boolean existsByTenantIdAndPositionId(UUID tenantId, UUID positionId);

    /**
     * The gym's employees, filtered and paged by id after a cursor: the same
     * shape as the client search, for the same reasons (see ClientRepository).
     * The caller lowercases and builds the name prefix; null means "do not
     * filter by this".
     */
    @Query("""
            select s from Staff s join Person p on p.id = s.userId
            where s.tenantId = :tenantId
              and (:status is null or s.status = :status)
              and (:branchId is null or s.mainBranchId = :branchId)
              and (:positionId is null or s.positionId = :positionId)
              and (:document is null or p.documentNumber = :document)
              and (:email is null or lower(p.email) = :email)
              and (:namePrefix is null
                   or lower(p.firstName) like :namePrefix
                   or lower(p.lastName) like :namePrefix)
              and (:after is null or s.id > :after)
            order by s.id
            """)
    List<Staff> search(UUID tenantId, ActivationStatus status, UUID branchId, UUID positionId,
            String document, String email, String namePrefix, UUID after, Limit limit);
}
