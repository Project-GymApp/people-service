package com.virtue.people.domain.registration;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

interface RegistrationRepository extends JpaRepository<Registration, UUID> {

    Optional<Registration> findByTenantIdAndLinkHash(UUID tenantId, String linkHash);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from Registration r where r.tenantId = :tenantId and r.linkHash = :linkHash")
    Optional<Registration> lockByLinkHash(UUID tenantId, String linkHash);

    @Query("select r.email from Registration r where r.tenantId = :tenantId and r.correctionHash = :correctionHash")
    Optional<String> addressToCorrect(UUID tenantId, String correctionHash);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from Registration r where r.tenantId = :tenantId and r.correctionHash = :correctionHash")
    Optional<Registration> lockByCorrectionHash(UUID tenantId, String correctionHash);
}
