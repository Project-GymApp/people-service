package com.virtue.people.domain.client;

import com.virtue.people.domain.person.ActivationStatus;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.Pageable;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface ClientRepository extends JpaRepository<Client, UUID> {

    Optional<Client> findByIdAndTenantId(UUID id, UUID tenantId);

    /** Holds the row until the transaction ends: a version check and its write as one. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Client c where c.id = :id and c.tenantId = :tenantId")
    Optional<Client> lockByIdAndTenantId(UUID id, UUID tenantId);

    Optional<Client> findByUserIdAndTenantId(UUID userId, UUID tenantId);

    boolean existsByUserIdAndTenantId(UUID userId, UUID tenantId);

    List<Client> findByTenantIdAndMainBranchId(UUID tenantId, UUID mainBranchId);

    List<Client> findByTenantIdAndIdIn(UUID tenantId, List<UUID> ids);

    /**
     * The gym's client list, filtered and paged.
     *
     * <p>Every filter is optional and null means "do not filter by this". The
     * query joins the person because a receptionist searches by who someone is —
     * name, document, email — not by the profile row.
     *
     * <p>No SQL function is applied to a parameter here. A null String arrives
     * from the driver as {@code bytea}, and {@code lower(bytea)} does not exist,
     * so the caller lowercases and builds the prefix before it gets here.
     *
     * <p>Written as an explicit join rather than a comma cross-product, and both
     * name halves are indexed (V10), because the OR across first and last name
     * otherwise left the planner a nested loop: 33 seconds for one member among
     * ten thousand, against a three-second budget.
     *
     * <p>Paging is by id after a cursor rather than by offset: an offset shifts
     * under concurrent registration, which in a busy gym means a client appearing
     * twice or not at all while someone pages through.
     */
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

    /**
     * The gym's clients for a report, by name. Offset paging
     * is enough here: a report is read, not edited, while it is paged.
     */
    @Query("""
            select c, p from Client c join Person p on p.id = c.userId
            where c.tenantId = :tenantId
              and (:status is null or c.status = :status)
              and (:branchId is null or c.mainBranchId = :branchId)
            order by lower(p.firstName), lower(p.lastName), c.id
            """)
    List<Object[]> listForReport(UUID tenantId, ActivationStatus status, UUID branchId, Pageable page);

    /** How many clients, by main branch and status. */
    @Query("""
            select c.mainBranchId, c.status, count(c) from Client c
            where c.tenantId = :tenantId
            group by c.mainBranchId, c.status
            """)
    List<Object[]> countByBranchAndStatus(UUID tenantId);
}
