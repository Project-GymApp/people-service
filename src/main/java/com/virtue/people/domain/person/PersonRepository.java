package com.virtue.people.domain.person;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

/**
 * Every query here is additionally constrained by the row-level security policy,
 * which is what makes a missing tenant scope return nothing rather than
 * everything. The explicit tenant predicates state intent; they are not what
 * provides the isolation.
 */
public interface PersonRepository extends JpaRepository<Person, UUID> {

    Optional<Person> findByIdAndTenantId(UUID id, UUID tenantId);

    /** Case-insensitive: email is the sign-in identifier (001 contract C1). */
    @Query("select p from Person p where p.tenantId = :tenantId and lower(p.email) = lower(:email)")
    Optional<Person> findByTenantAndEmail(UUID tenantId, String email);

    @Query("select p from Person p where p.tenantId = :tenantId "
            + "and p.documentType = :documentType and p.documentNumber = :documentNumber")
    Optional<Person> findByTenantAndDocument(UUID tenantId, String documentType,
            String documentNumber);
}
