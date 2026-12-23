package com.virtue.people.domain.client;

import com.virtue.people.domain.person.ActivationStatus;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.Pageable;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface ClientRepository extends JpaRepository<Client, UUID> {

    Optional<Client> findByIdAndTenantId(UUID id, UUID tenantId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Client c where c.id = :id and c.tenantId = :tenantId")
    Optional<Client> lockByIdAndTenantId(UUID id, UUID tenantId);

    Optional<Client> findByUserIdAndTenantId(UUID userId, UUID tenantId);

    boolean existsByUserIdAndTenantId(UUID userId, UUID tenantId);

    List<Client> findByTenantIdAndMainBranchId(UUID tenantId, UUID mainBranchId);

    List<Client> findByTenantIdAndIdIn(UUID tenantId, List<UUID> ids);

    @Query("""
            select c from Client c join Person p on p.id = c.userId
            where c.tenantId = :tenantId
              and (:status is null or c.status = :status)
              and (:branchId is null or c.mainBranchId = :branchId)
              and (:document is null or p.documentNumber = :document)
              and (:email is null or lower(p.email) = :email)
              and (:namePrefix is null
                   or lower(p.firstName) like :namePrefix
                   or lower(p.lastName) like :namePrefix)
              and (:after is null or c.id > :after)
            order by c.id
            """)
    List<Client> search(UUID tenantId, ActivationStatus status, UUID branchId, String document,
            String email, String namePrefix, UUID after, Limit limit);

    @Query("""
            select c from Client c
            where c.tenantId = :tenantId and c.registeredBy = SELF and c.enrolledAt is null and c.status = ACTIVE
              and (:after is null
                   or c.createdAt < (select a.createdAt from Client a where a.id = :after)
                   or (c.createdAt = (select a.createdAt from Client a where a.id = :after) and c.id < :after))
            order by c.createdAt desc, c.id desc
            """)
    List<Client> awaitingEnrollment(UUID tenantId, UUID after, Limit limit);

    @Query("""
            select count(c) from Client c
            where c.tenantId = :tenantId and c.registeredBy = SELF and c.enrolledAt is null and c.status = ACTIVE
            """)
    long countAwaitingEnrollment(UUID tenantId);

    @Modifying
    @Query("""
            update Client c set c.enrolledAt = :at
            where c.tenantId = :tenantId and c.id = :clientId and (c.enrolledAt is null or c.enrolledAt > :at)
            """)
    int markEnrolled(UUID tenantId, UUID clientId, Instant at);

    @Query("""
            select c, p from Client c join Person p on p.id = c.userId
            where c.tenantId = :tenantId
              and (:status is null or c.status = :status)
              and (:branchId is null or c.mainBranchId = :branchId)
            order by lower(p.firstName), lower(p.lastName), c.id
            """)
    List<Object[]> listForReport(UUID tenantId, ActivationStatus status, UUID branchId, Pageable page);

    @Query("""
            select c.mainBranchId, c.status, count(c) from Client c
            where c.tenantId = :tenantId
            group by c.mainBranchId, c.status
            """)
    List<Object[]> countByBranchAndStatus(UUID tenantId);
}
